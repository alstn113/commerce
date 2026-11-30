package com.commerce.user

import com.commerce.user.config.LocalAdminInitializer
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.test.context.ActiveProfiles
import java.util.Base64

@ActiveProfiles("local")
class LocalAdminInitializerIT : UserIntegrationTest() {
    @Autowired lateinit var localAdminInitializer: LocalAdminInitializer

    // 왜: 기동 때 만든 관리자를 지우지 않고 그대로 확인해야 해서 기반 클래스의 정리를 건너뜀
    override fun clean() {}

    private fun adminRows(): List<String?> {
        return userDatabase
            .sql("SELECT role FROM users WHERE email = 'admin@commerce.local'")
            .query(String::class.java)
            .list()
    }

    @Test
    fun `local 프로필로 기동하면 ADMIN 계정이 하나 생기고 그 계정으로 로그인한다`() {
        adminRows() shouldBe listOf("ADMIN")

        val token = userApi.post(
            path = "/api/v1/auth/tokens",
            body = mapOf(
                "email" to "admin@commerce.local",
                "password" to "local-admin-1234",
            ),
        )

        token.status shouldBe 200
        val payload = String(Base64.getUrlDecoder().decode((token.map["accessToken"] as String).split('.')[1]))
        payload shouldContain "ADMIN"
    }

    @Test
    fun `다시 실행해도 계정이 늘지 않는다`() {
        localAdminInitializer.run(DefaultApplicationArguments())
        localAdminInitializer.run(DefaultApplicationArguments())

        adminRows() shouldBe listOf("ADMIN")
    }
}
