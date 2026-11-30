package com.commerce.user.presentation.api

import com.commerce.user.application.IssueAccessTokenService
import com.commerce.user.presentation.api.dto.AccessTokenResponse
import com.commerce.user.presentation.api.dto.IssueAccessTokenRequest
import io.swagger.v3.oas.annotations.Operation
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class AccessTokenController(private val issueAccessTokenService: IssueAccessTokenService) {
    @Operation(summary = "로그인(액세스 토큰 발급)")
    @PostMapping("/api/v1/auth/tokens")
    fun issue(@RequestBody @Valid request: IssueAccessTokenRequest): ResponseEntity<AccessTokenResponse> {
        val command = request.toCommand()
        val result = issueAccessTokenService(command)
        val response = AccessTokenResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
