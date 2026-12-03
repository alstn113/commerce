package com.commerce.user.presentation.api.dto

import com.commerce.user.application.dto.UserResult

data class RecipientEmailResponse(val email: String) {
    companion object {
        fun from(result: UserResult): RecipientEmailResponse {
            return RecipientEmailResponse(result.email)
        }
    }
}
