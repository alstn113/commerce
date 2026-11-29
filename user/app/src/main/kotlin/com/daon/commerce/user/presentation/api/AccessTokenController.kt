package com.daon.commerce.user.presentation.api

import com.daon.commerce.user.application.IssueAccessTokenService
import com.daon.commerce.user.presentation.api.dto.AccessTokenResponse
import com.daon.commerce.user.presentation.api.dto.IssueAccessTokenRequest
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class AccessTokenController(private val issueAccessTokenService: IssueAccessTokenService) {
    @PostMapping("/auth/tokens")
    fun issue(@RequestBody @Valid request: IssueAccessTokenRequest): AccessTokenResponse {
        val command = request.toCommand()
        val result = issueAccessTokenService(command)
        return AccessTokenResponse.from(result)
    }
}
