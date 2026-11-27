package com.daon.commerce.user.infra.password

import com.daon.commerce.user.application.port.PasswordHashPort
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.stereotype.Component

@Component
class BCryptPasswordHashAdapter : PasswordHashPort {
    private val passwordEncoder = BCryptPasswordEncoder()
    private val unknownUserHash = passwordEncoder.encode(UNKNOWN_USER_PASSWORD)

    override fun hash(rawPassword: String): String {
        return checkNotNull(passwordEncoder.encode(rawPassword)) { "password not encoded" }
    }

    override fun matches(
        rawPassword: String,
        passwordHash: String?,
    ): Boolean {
        val matched = passwordEncoder.matches(rawPassword, passwordHash ?: unknownUserHash)
        return matched && passwordHash != null
    }

    companion object {
        private const val UNKNOWN_USER_PASSWORD = "unknown-user-password"
    }
}
