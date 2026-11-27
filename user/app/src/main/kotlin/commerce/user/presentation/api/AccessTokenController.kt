package commerce.user.presentation.api

import commerce.user.application.IssueAccessTokenService
import commerce.user.presentation.api.dto.AccessTokenResponse
import commerce.user.presentation.api.dto.IssueAccessTokenRequest
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
class AccessTokenController(private val issueAccessTokenService: IssueAccessTokenService) {
    @PostMapping("/auth/tokens")
    fun issue(@Valid @RequestBody request: IssueAccessTokenRequest): AccessTokenResponse {
        return AccessTokenResponse.from(issueAccessTokenService(request.toCommand()))
    }
}
