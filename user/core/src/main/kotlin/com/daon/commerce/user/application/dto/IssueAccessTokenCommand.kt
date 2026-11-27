package com.daon.commerce.user.application.dto

data class IssueAccessTokenCommand(
    val email: String,
    val password: String,
)
