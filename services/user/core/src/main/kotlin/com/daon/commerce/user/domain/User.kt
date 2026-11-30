package com.daon.commerce.user.domain

import java.time.Instant

data class User(
    val id: Long,
    val email: Email,
    val passwordHash: String,
    val name: String,
    val role: UserRole,
    val createdAt: Instant,
)
