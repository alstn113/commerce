package com.daon.commerce.user.domain

object PasswordPolicy {
    const val MAX_BYTES = 72

    fun exceedsMaxBytes(rawPassword: String): Boolean {
        return rawPassword.toByteArray(Charsets.UTF_8).size > MAX_BYTES
    }
}
