package com.commerce.user

import com.commerce.user.config.LocalAdminInitializer
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext

class LocalAdminInitializerProfileIT : UserIntegrationTest() {
    @Autowired lateinit var applicationContext: ApplicationContext

    @Test
    fun `local 프로필이 아니면 관리자 초기화 빈이 없고 관리자 계정도 생기지 않는다`() {
        applicationContext.getBeanNamesForType(LocalAdminInitializer::class.java).size shouldBe 0
        userDatabase
            .sql("SELECT COUNT(*) FROM users WHERE role = 'ADMIN'")
            .query(Int::class.java)
            .single() shouldBe 0
    }
}
