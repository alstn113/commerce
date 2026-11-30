package com.commerce.user.application

import com.commerce.user.domain.Email
import com.commerce.user.domain.User
import com.commerce.user.domain.UserRole
import java.time.Instant

interface UserRepository {
    fun insert(
        email: Email,
        passwordHash: String,
        name: String,
        createdAt: Instant,
        role: UserRole = UserRole.USER,
    ): Long

    fun findByEmail(email: Email): User?

    fun findById(id: Long): User?
}
