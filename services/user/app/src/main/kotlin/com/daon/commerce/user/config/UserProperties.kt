package com.daon.commerce.user.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("user")
data class UserProperties(
    val tokenIssuer: String,
    val accessTokenTtl: Duration,
    val signingKey: String? = null,
    val generateSigningKey: Boolean = false,
) {
    init {
        require(!signingKey.isNullOrBlank() || generateSigningKey) {
            "user.signing-key를 설정해야 합니다. 키를 만들어 쓰는 user.generate-signing-key=true는 테스트·로컬에서만 씁니다"
        }
    }
}
