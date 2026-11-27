package com.daon.commerce.user.application.port

import com.daon.commerce.user.domain.Email
import com.daon.commerce.user.domain.User
import java.time.Instant

interface UserRepository {
    fun insert(
        email: Email,
        passwordHash: String,
        name: String,
        createdAt: Instant,
    ): Long

    fun findByEmail(email: Email): User?

    fun findById(id: Long): User?
}
