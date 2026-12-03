package com.commerce.user.presentation.api

import com.commerce.user.application.GetUserService
import com.commerce.user.application.RegisterUserService
import com.commerce.user.application.dto.UserQuery
import com.commerce.user.presentation.api.dto.RecipientEmailResponse
import com.commerce.user.presentation.api.dto.RegisterUserRequest
import com.commerce.user.presentation.api.dto.RegisteredUserResponse
import com.commerce.user.presentation.api.dto.UserResponse
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class UserController(
    private val registerUserService: RegisterUserService,
    private val getUserService: GetUserService,
) {
    @PostMapping("/api/v1/users")
    fun register(@Valid @RequestBody request: RegisterUserRequest): ResponseEntity<RegisteredUserResponse> {
        val command = request.toCommand()
        val userId = registerUserService(command)
        val response = RegisteredUserResponse(userId)
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response)
    }

    @GetMapping("/internal/v1/users/{userId}/email")
    fun email(@PathVariable userId: Long): ResponseEntity<RecipientEmailResponse> {
        val query = UserQuery(userId)
        val result = getUserService(query)
        val response = RecipientEmailResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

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
