package com.daon.commerce.user.application

import com.daon.commerce.user.application.dto.RegisterUserCommand
import com.daon.commerce.user.application.exception.PasswordTooLongException
import com.daon.commerce.user.application.port.PasswordHashPort
import com.daon.commerce.user.application.port.UserRepository
import com.daon.commerce.user.domain.Email
import com.daon.commerce.user.domain.PasswordPolicy
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class RegisterUserService(
    private val userRepository: UserRepository,
    private val passwordHashPort: PasswordHashPort,
    private val clock: Clock,
) {
    operator fun invoke(command: RegisterUserCommand): Long {
        if (PasswordPolicy.exceedsMaxBytes(command.password)) {
            throw PasswordTooLongException(PasswordPolicy.MAX_BYTES)
        }
        return userRepository.insert(
            email = Email.of(command.email),
            passwordHash = passwordHashPort.hash(command.password),
            name = command.name.trim(),
            createdAt = clock.instant(),
        )
    }
}
