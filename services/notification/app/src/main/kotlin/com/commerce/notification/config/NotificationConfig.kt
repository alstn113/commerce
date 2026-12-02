package com.commerce.notification.config

import com.commerce.notification.domain.RetryPolicy
import com.commerce.notification.infra.sender.FakeMessageVendorClient
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class NotificationConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    fun messageVendorClient(): FakeMessageVendorClient {
        return FakeMessageVendorClient()
    }

    @Bean
    fun retryPolicy(notificationProperties: NotificationProperties): RetryPolicy {
        return RetryPolicy(notificationProperties.maxAttempts)
    }
}
