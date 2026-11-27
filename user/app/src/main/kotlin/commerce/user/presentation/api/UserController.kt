package commerce.user.presentation.api

import commerce.user.application.GetUserService
import commerce.user.application.RegisterUserService
import commerce.user.application.dto.UserQuery
import commerce.user.presentation.api.dto.RegisterUserRequest
import commerce.user.presentation.api.dto.RegisteredUserResponse
import commerce.user.presentation.api.dto.UserResponse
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
    fun register(@Valid @RequestBody request: RegisterUserRequest): ResponseEntity<RegisteredUserResponse> {
        val userId = registerUserService(request.toCommand())
        return ResponseEntity.status(HttpStatus.CREATED).body(RegisteredUserResponse(userId))
    }

    @GetMapping("/users/me")
    fun me(@CurrentUserId userId: Long): UserResponse {
        return UserResponse.from(getUserService(UserQuery(userId)))
    }
}
