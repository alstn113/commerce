package com.commerce.user.presentation.api

import com.commerce.user.application.GetUserService
import com.commerce.user.application.RegisterUserService
import com.commerce.user.application.dto.UserQuery
import com.commerce.user.config.OpenApiConfig
import com.commerce.user.presentation.api.dto.RegisterUserRequest
import com.commerce.user.presentation.api.dto.RegisteredUserResponse
import com.commerce.user.presentation.api.dto.UserResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class UserController(
    private val registerUserService: RegisterUserService,
    private val getUserService: GetUserService,
) {
    @Operation(summary = "회원 가입")
    @ApiResponse(responseCode = "201", description = "가입했습니다. 본문의 userId로 로그인합니다.")
    @PostMapping("/api/v1/users")
    fun register(@RequestBody @Valid request: RegisterUserRequest): ResponseEntity<RegisteredUserResponse> {
        val command = request.toCommand()
        val userId = registerUserService(command)
        val response = RegisteredUserResponse(userId)
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response)
    }

    @Operation(summary = "내 정보 조회")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT)
    @GetMapping("/api/v1/users/me")
    fun me(@CurrentUserId userId: Long): ResponseEntity<UserResponse> {
        val query = UserQuery(userId)
        val result = getUserService(query)
        val response = UserResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
