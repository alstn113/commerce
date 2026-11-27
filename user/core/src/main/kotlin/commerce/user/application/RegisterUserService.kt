package commerce.user.application

import commerce.user.application.dto.RegisterUserCommand
import commerce.user.application.exception.PasswordTooLongException
import commerce.user.application.port.PasswordHashPort
import commerce.user.application.port.UserRepository
import commerce.user.domain.Email
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class RegisterUserService(
    private val userRepository: UserRepository,
    private val passwordHashPort: PasswordHashPort,
    private val clock: Clock,
) {
    operator fun invoke(command: RegisterUserCommand): Long {
        if (command.password.toByteArray(Charsets.UTF_8).size > PASSWORD_MAX_BYTES) {
            throw PasswordTooLongException(PASSWORD_MAX_BYTES)
        }
        return userRepository.insert(
            email = Email.of(command.email),
            passwordHash = passwordHashPort.hash(command.password),
            name = command.name.trim(),
            createdAt = clock.instant(),
        )
    }

    companion object {
        const val PASSWORD_MAX_BYTES = 72
    }
}
