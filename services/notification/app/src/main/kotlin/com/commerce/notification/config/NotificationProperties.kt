package com.commerce.notification.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("notification")
data class NotificationProperties(val maxAttempts: Int)
