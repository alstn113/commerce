package com.commerce.system.contract

import com.commerce.support.JwksStub
import com.commerce.support.TestJwt
import com.commerce.system.support.AbstractApiTest
import com.commerce.system.support.Env
import com.commerce.system.support.TestTokens
import com.commerce.user.domain.UserRole
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeType
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI
import java.util.Base64

class UserTokenContractTest : AbstractApiTest() {
    private val objectMapper = jacksonObjectMapper()

    private fun partOf(token: String, index: Int): JsonNode {
        return objectMapper.readTree(Base64.getUrlDecoder().decode(token.split('.')[index]))
    }

    private fun shapeOf(node: JsonNode): Map<String, JsonNodeType> {
        return node.properties().associate { (name, value) -> name to value.nodeType }
    }

    @Test
    fun `user가 발급한 토큰과 TestJwt 토큰은 헤더와 클레임의 이름·종류·값이 같은 모양이다`() {
        val issued = TestTokens.issue(userId = 7, role = UserRole.USER)
        val local = TestJwt.token(userId = 7)

        shapeOf(partOf(local, HEADER)) shouldBe shapeOf(partOf(issued, HEADER))
        partOf(local, HEADER)["alg"] shouldBe partOf(issued, HEADER)["alg"]
        shapeOf(partOf(local, PAYLOAD)) shouldBe shapeOf(partOf(issued, PAYLOAD))
        listOf("iss", "sub", "roles").forEach { claim ->
            partOf(local, PAYLOAD)[claim] shouldBe partOf(issued, PAYLOAD)[claim]
        }
        val issuedPayload = partOf(issued, PAYLOAD)
        val localPayload = partOf(local, PAYLOAD)
        localPayload["exp"].asLong() - localPayload["iat"].asLong() shouldBe
            issuedPayload["exp"].asLong() - issuedPayload["iat"].asLong()
    }

    @Test
    fun `관리자 토큰도 user 발급과 같은 sub와 roles를 쓴다`() {
        val issued = partOf(TestTokens.admin(), PAYLOAD)
        val local = partOf(TestJwt.admin(), PAYLOAD)

        local["sub"] shouldBe issued["sub"]
        local["roles"] shouldBe issued["roles"]
    }

    @Test
    fun `JwksStub는 user의 JWKS와 같은 모양의 키를 내보내고 TestJwt 토큰의 서명을 검증하게 한다`() {
        val real = objectMapper.readTree(URI(Env.jwkSetUri).toURL().readText())
        val stub = objectMapper.readTree(URI(JwksStub.jwkSetUri).toURL().readText())

        shapeOf(stub["keys"].single()) shouldBe shapeOf(real["keys"].single())
        stub["keys"].single()["kid"] shouldBe objectMapper.readTree(TestJwt.jwks)["keys"].single()["kid"]
        val decoder = NimbusJwtDecoder.withJwkSetUri(JwksStub.jwkSetUri).build()
        decoder.decode(TestJwt.token(userId = 7)).subject shouldBe "7"
    }

    @Test
    fun `로그인으로 받은 토큰을 주문 서비스가 user의 JWKS로 검증해 받는다`() {
        val credentials = mapOf("email" to "buyer@example.com", "password" to "password-1234")
        userApi.post("/api/v1/users", credentials + ("name" to "구매자")).status shouldBe 201
        val accessToken = userApi.post("/api/v1/auth/tokens", credentials).map["accessToken"] as String

        orderApi.withToken(accessToken).get("/api/v1/cart").status shouldBe 200
    }

    companion object {
        private const val HEADER = 0
        private const val PAYLOAD = 1
    }
}
