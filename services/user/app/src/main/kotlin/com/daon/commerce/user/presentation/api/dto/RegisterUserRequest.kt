package com.daon.commerce.user.presentation.api.dto

import com.daon.commerce.user.application.dto.RegisterUserCommand
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class RegisterUserRequest(
    @field:NotBlank
    @field:Email
    @field:Size(max = 255)
    val email: String,
    @field:NotBlank
    @field:Size(min = 8, max = 72)
    val password: String,
    @field:NotBlank
    @field:Size(max = 50)
    val name: String,
) {
    fun toCommand(): RegisterUserCommand {
        return RegisterUserCommand(
            email = email,
            password = password,
            name = name,
        )
    }
}
