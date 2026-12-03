package com.commerce.notification.config

import com.commerce.notification.domain.RetryPolicy
import com.commerce.notification.infra.sender.SesMessageVendorClient
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import tools.jackson.databind.ObjectMapper
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class NotificationConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    @Profile("!local & !test")
    fun messageVendorClient(properties: MailProperties, objectMapper: ObjectMapper): SesMessageVendorClient {
        return SesMessageVendorClient.regional(
            properties.userBaseUrl,
            properties.serviceToken,
            properties.from,
            properties.region,
            objectMapper,
        )
    }

    @Bean
    @Profile("local", "test")
    fun localMessageVendorClient(properties: MailProperties, objectMapper: ObjectMapper): SesMessageVendorClient {
        return SesMessageVendorClient.local(
            properties.userBaseUrl,
            properties.serviceToken,
            properties.from,
            requireNotNull(properties.baseUrl),
            objectMapper,
        )
    }

    @Bean
    fun retryPolicy(notificationProperties: NotificationProperties): RetryPolicy {
        return RetryPolicy(notificationProperties.maxAttempts)
    }
}
