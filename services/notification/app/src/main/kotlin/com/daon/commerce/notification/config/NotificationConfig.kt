package com.daon.commerce.notification.config

import com.daon.commerce.notification.domain.RetryPolicy
import com.daon.commerce.notification.infra.sender.FakeMessageVendorClient
import com.daon.commerce.notification.infra.sender.MessageVendorClient
import org.springframework.beans.factory.annotation.Value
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
    fun retryPolicy(@Value("\${notification.max-attempts}") maxAttempts: Int): RetryPolicy {
        return RetryPolicy(maxAttempts)
    }
}
