package com.daon.commerce.notification.config

import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt

class AccessTokenClaimsValidator : OAuth2TokenValidator<Jwt> {
    override fun validate(token: Jwt): OAuth2TokenValidatorResult {
        if (token.expiresAt == null || !isPositiveUserId(token.subject)) {
            return OAuth2TokenValidatorResult.failure(
                OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "exp와 양의 정수 sub가 필요합니다", null),
            )
        }
        return OAuth2TokenValidatorResult.success()
    }

    private fun isPositiveUserId(subject: String?): Boolean {
        val userId = subject?.toLongOrNull() ?: return false
        return userId > 0 && userId.toString() == subject
    }
}
