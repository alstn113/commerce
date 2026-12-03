package com.commerce.notification.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("notification.mail")
data class MailProperties(
    val region: String,
    val baseUrl: String? = null,
    val from: String,
    val userBaseUrl: String,
    val serviceToken: String,
) {
    init {
        require(region.isNotBlank() && from.isNotBlank() && serviceToken.isNotBlank()) {
            "SES 리전, 발신 주소, 내부 서비스 토큰을 설정해야 합니다"
        }
    }
}
