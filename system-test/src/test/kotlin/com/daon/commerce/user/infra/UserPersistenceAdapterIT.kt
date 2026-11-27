package com.daon.commerce.user.infra

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.user.application.exception.EmailAlreadyUsedException
import com.daon.commerce.user.application.port.UserRepository
import com.daon.commerce.user.domain.Email
import io.kotest.assertions.throwables.shouldThrow
import org.junit.jupiter.api.Test
import org.springframework.dao.DataIntegrityViolationException
import java.time.Instant

class UserPersistenceAdapterIT : AbstractIntegrationTest() {
    private val userRepository: UserRepository
        get() {
            return Env.userApp.getBean(UserRepository::class.java)
        }

    private fun insert(
        email: String,
        name: String = "구매자",
    ): Long {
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
}
