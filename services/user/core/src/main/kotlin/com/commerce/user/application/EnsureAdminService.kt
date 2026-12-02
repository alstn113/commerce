package com.commerce.user.application

import com.commerce.user.application.dto.EnsureAdminResult
import com.commerce.user.application.dto.RegisterUserCommand
import com.commerce.user.application.exception.EmailAlreadyUsedException
import com.commerce.user.domain.Email
import com.commerce.user.domain.UserRole
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class EnsureAdminService(
    private val userRepository: UserRepository,
    private val passwordHasher: PasswordHasher,
    private val clock: Clock,
) {
    operator fun invoke(command: RegisterUserCommand): EnsureAdminResult {
        val email = Email.of(command.email)
        val currentUser = userRepository.findByEmail(email)
        if (currentUser == null && insertAdmin(email, command)) {
            return EnsureAdminResult.CREATED
        }
        // 왜: 조회 직후 다른 요청이 같은 이메일을 먼저 등록할 수 있음
        val existingUser = currentUser ?: checkNotNull(userRepository.findByEmail(email)) { "admin email vanished" }
        if (existingUser.role == UserRole.ADMIN) {
            return EnsureAdminResult.ALREADY_ADMIN
        }
        return EnsureAdminResult.EXISTING_USER_NOT_PROMOTED
    }

    private fun insertAdmin(email: Email, command: RegisterUserCommand): Boolean {
        try {
            userRepository.insert(
                email = email,
                passwordHash = passwordHasher.hash(command.password),
                name = command.name.trim(),
                createdAt = clock.instant(),
                role = UserRole.ADMIN,
            )
            return true
        } catch (exception: EmailAlreadyUsedException) {
            return false
        }
    }
}
