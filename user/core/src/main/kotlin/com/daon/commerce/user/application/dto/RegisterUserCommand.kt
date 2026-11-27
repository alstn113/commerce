package com.daon.commerce.user.application.dto

data class RegisterUserCommand(
    val email: String,
    val password: String,
    val name: String,
)
