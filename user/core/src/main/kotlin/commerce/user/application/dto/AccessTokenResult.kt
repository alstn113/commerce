package commerce.user.application.dto

data class AccessTokenResult(
    val accessToken: String,
    val expiresInSeconds: Long,
)
