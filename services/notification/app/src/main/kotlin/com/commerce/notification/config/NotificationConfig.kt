package com.commerce.notification.config

import com.commerce.notification.domain.RetryPolicy
import com.commerce.notification.infra.sender.FakeMessageVendorClient
import com.commerce.notification.infra.sender.MessageVendorClient
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration
class NotificationConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    @ConditionalOnMissingBean
    fun messageVendorClient(): MessageVendorClient {
        return FakeMessageVendorClient()
    }

    @Bean
    fun retryPolicy(notificationProperties: NotificationProperties): RetryPolicy {
        return RetryPolicy(notificationProperties.maxAttempts)
    }
}
