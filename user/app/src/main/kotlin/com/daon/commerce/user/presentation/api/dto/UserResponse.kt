package com.daon.commerce.user.presentation.api.dto

import com.daon.commerce.user.application.dto.UserResult
import java.time.Instant

data class UserResponse(
    val userId: Long,
    val email: String,
    val name: String,
    val createdAt: Instant,
) {
    companion object {
        fun from(result: UserResult): UserResponse {
            return UserResponse(
                userId = result.userId,
                email = result.email,
                name = result.name,
                createdAt = result.createdAt,
            )
        }
    }
}
