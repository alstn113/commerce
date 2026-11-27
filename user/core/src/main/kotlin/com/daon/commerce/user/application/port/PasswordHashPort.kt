package com.daon.commerce.user.application.port

interface PasswordHashPort {
    fun hash(rawPassword: String): String

    fun matches(
        rawPassword: String,
        passwordHash: String?,
    ): Boolean
}
