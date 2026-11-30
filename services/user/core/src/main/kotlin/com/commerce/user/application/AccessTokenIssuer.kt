package com.commerce.user.application

import com.commerce.user.application.dto.AccessTokenResult
import com.commerce.user.domain.UserRole
import java.time.Instant

interface AccessTokenIssuer {
    fun issue(userId: Long, role: UserRole, issuedAt: Instant): AccessTokenResult
}
