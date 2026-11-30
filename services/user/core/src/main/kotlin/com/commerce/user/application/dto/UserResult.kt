package com.commerce.user.application.dto

import com.commerce.user.domain.User
import java.time.Instant

data class UserResult(
    val userId: Long,
    val email: String,
    val name: String,
    val createdAt: Instant,
) {
    companion object {
        fun from(user: User): UserResult {
            return UserResult(
                userId = user.id,
                email = user.email.value,
                name = user.name,
                createdAt = user.createdAt,
            )
        }
    }
}
