package commerce.user.presentation.api.dto

import commerce.user.application.dto.IssueAccessTokenCommand
import jakarta.validation.constraints.NotBlank

data class IssueAccessTokenRequest(
    @field:NotBlank
    val email: String,
    @field:NotBlank
    val password: String,
) {
    fun toCommand(): IssueAccessTokenCommand {
        return IssueAccessTokenCommand(
            email = email,
            password = password,
        )
    }
}
