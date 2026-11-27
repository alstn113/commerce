package com.daon.commerce.user.presentation.api.dto

import com.daon.commerce.user.application.dto.IssueAccessTokenCommand
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class IssueAccessTokenRequest(
    @field:NotBlank
    val email: String,
    @field:NotBlank
    @field:Size(min = 8, max = 72)
    val password: String,
) {
    fun toCommand(): IssueAccessTokenCommand {
        return IssueAccessTokenCommand(
            email = email,
            password = password,
        )
    }
}
