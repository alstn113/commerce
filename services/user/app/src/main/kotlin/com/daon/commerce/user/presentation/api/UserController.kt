package com.daon.commerce.user.presentation.api

import com.daon.commerce.user.application.GetUserService
import com.daon.commerce.user.application.RegisterUserService
import com.daon.commerce.user.application.dto.UserQuery
import com.daon.commerce.user.presentation.api.dto.RegisterUserRequest
import com.daon.commerce.user.presentation.api.dto.RegisteredUserResponse
import com.daon.commerce.user.presentation.api.dto.UserResponse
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
    @PostMapping("/users")
    fun register(@RequestBody @Valid request: RegisterUserRequest): ResponseEntity<RegisteredUserResponse> {
        val command = request.toCommand()
        val userId = registerUserService(command)
        val response = RegisteredUserResponse(userId)
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response)
    }

    @GetMapping("/users/me")
    fun me(@CurrentUserId userId: Long): UserResponse {
        val query = UserQuery(userId)
        val result = getUserService(query)
        return UserResponse.from(result)
    }
}
