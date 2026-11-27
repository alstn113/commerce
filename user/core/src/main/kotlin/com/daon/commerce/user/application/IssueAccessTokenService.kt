package com.daon.commerce.user.application

import com.daon.commerce.user.application.dto.AccessTokenResult
import com.daon.commerce.user.application.dto.IssueAccessTokenCommand
import com.daon.commerce.user.application.exception.InvalidCredentialsException
import com.daon.commerce.user.application.exception.PasswordTooLongException
import com.daon.commerce.user.application.port.AccessTokenPort
import com.daon.commerce.user.application.port.PasswordHashPort
import com.daon.commerce.user.application.port.UserRepository
import com.daon.commerce.user.domain.Email
import com.daon.commerce.user.domain.PasswordPolicy
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class IssueAccessTokenService(
    private val userRepository: UserRepository,
    private val passwordHashPort: PasswordHashPort,
    private val accessTokenPort: AccessTokenPort,
    private val clock: Clock,
) {
    operator fun invoke(command: IssueAccessTokenCommand): AccessTokenResult {
        if (PasswordPolicy.exceedsMaxBytes(command.password)) {
            throw PasswordTooLongException(PasswordPolicy.MAX_BYTES)
        }
        val user = userRepository.findByEmail(Email.of(command.email))
        val matched = passwordHashPort.matches(
            rawPassword = command.password,
            passwordHash = user?.passwordHash,
        )
        if (user == null || !matched) {
            throw InvalidCredentialsException()
        }
        return accessTokenPort.issue(
            userId = user.id,
            role = user.role,
            issuedAt = clock.instant(),
        )
    }
}
