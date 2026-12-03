package com.commerce.notification.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("notification")
data class NotificationProperties(val maxAttempts: Int, val consumerBackoff: ConsumerBackoff = ConsumerBackoff()) {
    data class ConsumerBackoff(
        val initial: Duration = Duration.ofMillis(500),
        val max: Duration = Duration.ofSeconds(30),
    )
}
