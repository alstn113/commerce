package com.commerce.user.infra

import com.commerce.support.Containers
import com.commerce.support.DataCleaner
import com.commerce.user.application.UserRepository
import com.commerce.user.application.exception.EmailAlreadyUsedException
import com.commerce.user.domain.Email
import io.kotest.assertions.throwables.shouldThrow
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
class UserPersistenceAdapterIT {
    @Autowired lateinit var userRepository: UserRepository

    @Autowired lateinit var jdbcClient: JdbcClient

    @BeforeEach
    fun cleanTables() {
        DataCleaner.clean(jdbcClient)
    }

    private fun insert(email: String, name: String = "구매자"): Long {
        return userRepository.insert(
            email = Email.of(email),
            passwordHash = "hashed",
            name = name,
            createdAt = Instant.parse("2026-11-27T00:00:00Z"),
        )
    }

    @Test
    fun `이메일 유일 제약을 어기면 이메일 중복으로 바꾼다`() {
        insert("buyer@example.com")

        shouldThrow<EmailAlreadyUsedException> { insert("buyer@example.com") }
    }

    @Test
    fun `이메일이 아닌 무결성 위반은 이메일 중복으로 바꾸지 않고 그대로 던진다`() {
        shouldThrow<DataIntegrityViolationException> {
            insert(email = "buyer@example.com", name = "가".repeat(51))
        }
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { Containers.mysql.jdbcUrl }
            registry.add("spring.datasource.username") { Containers.mysql.username }
            registry.add("spring.datasource.password") { Containers.mysql.password }
        }
    }
}
