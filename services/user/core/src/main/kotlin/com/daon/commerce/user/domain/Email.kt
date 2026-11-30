package com.daon.commerce.user.domain

@JvmInline
value class Email private constructor(val value: String) {
    companion object {
        fun of(rawEmail: String): Email {
            return Email(rawEmail.trim().lowercase())
        }
    }
}
