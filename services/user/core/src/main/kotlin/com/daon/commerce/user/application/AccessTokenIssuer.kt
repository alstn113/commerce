package com.daon.commerce.user.application

import com.daon.commerce.user.application.dto.AccessTokenResult
import com.daon.commerce.user.domain.UserRole
import java.time.Instant

interface AccessTokenIssuer {
    fun issue(userId: Long, role: UserRole, issuedAt: Instant): AccessTokenResult
}
