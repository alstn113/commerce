package com.commerce.user.infra.persistence

import com.commerce.user.application.UserRepository
import com.commerce.user.application.exception.EmailAlreadyUsedException
import com.commerce.user.domain.Email
import com.commerce.user.domain.User
import com.commerce.user.domain.UserRole
import com.commerce.user.infra.persistence.entity.UserEntity
import com.commerce.user.infra.persistence.repository.UserJpaRepository
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class UserPersistenceAdapter(private val userJpaRepository: UserJpaRepository) : UserRepository {
    @Transactional
    override fun insert(
        email: Email,
        passwordHash: String,
        name: String,
        createdAt: Instant,
        role: UserRole,
    ): Long {
        val entity = UserEntity(
            email = email.value,
            passwordHash = passwordHash,
            name = name,
            createdAt = createdAt,
            role = role,
        )
        try {
            return checkNotNull(userJpaRepository.saveAndFlush(entity).id) { "user not persisted" }
        } catch (exception: DataIntegrityViolationException) {
            if (violatesEmailUnique(exception)) {
                throw EmailAlreadyUsedException(exception)
            }
            throw exception
        }
    }

    private fun violatesEmailUnique(exception: DataIntegrityViolationException): Boolean {
        val constraintName = (exception.cause as? ConstraintViolationException)?.constraintName ?: return false
        return constraintName.substringAfterLast('.') == EMAIL_UNIQUE_KEY
    }

    @Transactional(readOnly = true)
    override fun findByEmail(email: Email): User? {
        return userJpaRepository.findByEmail(email.value)?.toDomain()
    }

    @Transactional(readOnly = true)
    override fun findById(id: Long): User? {
        return userJpaRepository.findByIdOrNull(id)?.toDomain()
    }

    companion object {
        private const val EMAIL_UNIQUE_KEY = "uk_users_email"
    }
}
