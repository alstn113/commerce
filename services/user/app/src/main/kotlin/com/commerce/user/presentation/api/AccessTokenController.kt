package com.commerce.user.presentation.api

import com.commerce.user.application.IssueAccessTokenService
import com.commerce.user.presentation.api.dto.AccessTokenResponse
import com.commerce.user.presentation.api.dto.IssueAccessTokenRequest
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class AccessTokenController(private val issueAccessTokenService: IssueAccessTokenService) {
    @PostMapping("/api/v1/auth/tokens")
    fun issue(@Valid @RequestBody request: IssueAccessTokenRequest): ResponseEntity<AccessTokenResponse> {
        val command = request.toCommand()
        val result = issueAccessTokenService(command)
        val response = AccessTokenResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
