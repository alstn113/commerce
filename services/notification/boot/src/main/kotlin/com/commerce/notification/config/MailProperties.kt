package com.commerce.notification.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("notification.mail")
data class MailProperties(
    val region: String,
    val from: String,
    val userBaseUrl: String,
    val serviceToken: String,
)
