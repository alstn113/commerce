package com.commerce.user.presentation

import com.commerce.support.HttpResult
import com.commerce.support.InternalService
import com.commerce.support.concurrently
import com.commerce.user.UserIntegrationTest
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.util.Base64

class UserControllerApiTest : UserIntegrationTest() {
    private fun register(email: String, password: String = PASSWORD): HttpResult {
        return userApi.post(
            path = "/api/v1/users",
            body = mapOf(
                "email" to email,
                "password" to password,
                "name" to "구매자",
            ),
        )
    }

    private fun login(email: String, password: String): HttpResult {
        return userApi.post(
            path = "/api/v1/auth/tokens",
            body = mapOf(
                "email" to email,
                "password" to password,
            ),
        )
    }

    @Test
    fun `가입하고 로그인한 토큰으로 내 정보를 본다`() {
        val registered = register("Buyer@Example.com")
        registered.status shouldBe 201
        val userId = (registered.map["userId"] as Number).toLong()

        val token = login(email = "buyer@example.com", password = PASSWORD)
        token.status shouldBe 200
        token.map["tokenType"] shouldBe "Bearer"
        token.map["expiresIn"] shouldBe 900

        val profile = userApi.withToken(token.map["accessToken"] as String).get("/api/v1/users/me")
        profile.status shouldBe 200
        (profile.map["userId"] as Number).toLong() shouldBe userId
        profile.map["email"] shouldBe "buyer@example.com"
        profile.map["name"] shouldBe "구매자"
        profile.map.keys shouldBe setOf("userId", "email", "name", "createdAt")
    }

    @Test
    fun `대소문자만 다른 같은 이메일로 다시 가입하면 409와 EMAIL_ALREADY_USED를 준다`() {
        register("buyer@example.com").status shouldBe 201
        val again = register("BUYER@example.com")
        again.status shouldBe 409
        again.map["code"] shouldBe "EMAIL_ALREADY_USED"
    }

    @Test
    fun `같은 이메일로 동시에 가입하면 한 명만 가입하고 나머지는 409를 받는다`() {
        val statuses = concurrently(5) { register("race@example.com").status }
        statuses shouldContainExactlyInAnyOrder listOf(201, 409, 409, 409, 409)
        userDatabase
            .sql("SELECT COUNT(*) FROM users")
            .query(Int::class.java)
            .single() shouldBe 1
    }

    @Test
    fun `이메일 형식이 틀리거나 비밀번호가 8자보다 짧으면 400과 틀린 필드를 준다`() {
        val badEmail = register("not-an-email")
        badEmail.status shouldBe 400
        badEmail.map["code"] shouldBe "BAD_REQUEST"
        badEmail.map["field"] shouldBe "email"

        val shortPassword = register(email = "buyer@example.com", password = "short")
        shortPassword.status shouldBe 400
        shortPassword.map["field"] shouldBe "password"
    }

    @Test
    fun `UTF-8로 72바이트를 넘는 비밀번호는 400과 PASSWORD_TOO_LONG을 준다`() {
        val response = register(email = "buyer@example.com", password = "가".repeat(25))
        response.status shouldBe 400
        response.map["code"] shouldBe "PASSWORD_TOO_LONG"
    }

    @Test
    fun `가입과 로그인은 같은 비밀번호 정책을 쓴다`() {
        val longest = "가".repeat(24)
        register(email = "buyer@example.com", password = longest).status shouldBe 201
        login(email = "buyer@example.com", password = longest).status shouldBe 200

        val tooLong = login(email = "buyer@example.com", password = longest + "a")
        tooLong.status shouldBe 400
        tooLong.map["code"] shouldBe "PASSWORD_TOO_LONG"

        val blank = " ".repeat(8)
        register(email = "blank@example.com", password = blank).map["field"] shouldBe "password"
        login(email = "blank@example.com", password = blank).map["field"] shouldBe "password"
        login(email = "buyer@example.com", password = "short").status shouldBe 400
    }

    @Test
    fun `비밀번호가 틀려도 없는 이메일이어도 똑같이 401과 INVALID_CREDENTIALS를 준다`() {
        register("buyer@example.com").status shouldBe 201

        val wrongPassword = login(email = "buyer@example.com", password = "wrong-password")
        val unknownEmail = login(email = "nobody@example.com", password = PASSWORD)

        wrongPassword.status shouldBe 401
        unknownEmail.status shouldBe 401
        wrongPassword.body shouldBe mapOf("code" to "INVALID_CREDENTIALS")
        unknownEmail.body shouldBe wrongPassword.body
    }

    @Test
    fun `토큰 없이 내 정보를 보면 401과 UNAUTHORIZED를 준다`() {
        val response = userApi.get("/api/v1/users/me")
        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
    }

    @Test
    fun `JWKS는 공개 키만 내보내고 로그인 토큰의 kid는 그 키를 가리킨다`() {
        val jwks = userApi.get("/.well-known/jwks.json")
        jwks.status shouldBe 200
        val key = (jwks.map["keys"] as List<*>).single() as Map<*, *>
        key["kty"] shouldBe "RSA"
        key.keys.filterIsInstance<String>().toSet() shouldBe setOf("kty", "e", "kid", "n")

        register("buyer@example.com").status shouldBe 201
        val accessToken = login(email = "buyer@example.com", password = PASSWORD).map["accessToken"] as String
        val header = String(Base64.getUrlDecoder().decode(accessToken.substringBefore('.')))
        header shouldContain "\"kid\":\"${key["kid"]}\""
    }

    @Test
    fun `내부 토큰이 있는 호출에만 회원의 수신 주소를 준다`() {
        val registered = register("Receipt@Example.com")
        val path = "/internal/v1/users/${registered.map["userId"]}/email"
        val userToken = login("receipt@example.com", PASSWORD).map["accessToken"] as String
        userApi.get(path).status shouldBe 401
        userApi.withToken(userToken).get(path).status shouldBe 403
        val internalApi = userApi.withHeader("X-Internal-Service-Token", InternalService.TOKEN)
        internalApi.get(path).map shouldBe mapOf("email" to "receipt@example.com")
        internalApi.get("/internal/v1/users/9999/email").status shouldBe 404
    }

    companion object {
        private const val PASSWORD = "password-1234"
    }
}
