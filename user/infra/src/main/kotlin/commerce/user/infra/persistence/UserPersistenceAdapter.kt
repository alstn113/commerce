package commerce.user.infra.persistence

import commerce.user.application.exception.EmailAlreadyUsedException
import commerce.user.application.port.UserRepository
import commerce.user.domain.Email
import commerce.user.domain.User
import commerce.user.infra.persistence.entity.UserEntity
import commerce.user.infra.persistence.repository.UserJpaRepository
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
    ): Long {
        val entity = UserEntity(
            email = email.value,
            passwordHash = passwordHash,
            name = name,
            createdAt = createdAt,
        )
        try {
            return checkNotNull(userJpaRepository.saveAndFlush(entity).id) { "user not persisted" }
        } catch (exception: DataIntegrityViolationException) {
            throw EmailAlreadyUsedException(exception)
        }
    }

    @Transactional(readOnly = true)
    override fun findByEmail(email: Email): User? {
        return userJpaRepository.findByEmail(email.value)?.toDomain()
    }

    @Transactional(readOnly = true)
    override fun findById(id: Long): User? {
        return userJpaRepository.findByIdOrNull(id)?.toDomain()
    }
}
