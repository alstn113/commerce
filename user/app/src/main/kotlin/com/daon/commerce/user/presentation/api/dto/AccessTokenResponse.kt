package com.daon.commerce.user.presentation.api.dto

import com.daon.commerce.user.application.dto.AccessTokenResult

data class AccessTokenResponse(
    val accessToken: String,
    val tokenType: String,
    val expiresIn: Long,
) {
    companion object {
        private const val BEARER = "Bearer"

        fun from(result: AccessTokenResult): AccessTokenResponse {
            return AccessTokenResponse(
                accessToken = result.accessToken,
                tokenType = BEARER,
                expiresIn = result.expiresInSeconds,
            )
        }
    }
}
