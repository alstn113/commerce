package com.commerce.notification.config

import com.commerce.notification.domain.RetryPolicy
import com.commerce.notification.infra.sender.AlimtalkMessageVendorClient
import com.commerce.notification.infra.sender.RedisNotificationSendLimiter
import com.commerce.notification.infra.sender.SesMessageVendorClient
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.data.redis.core.StringRedisTemplate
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
        require(
            properties.region.isNotBlank() && properties.from.isNotBlank() && properties.serviceToken.isNotBlank(),
        ) {
            "SES 리전, 발신 주소, 내부 서비스 토큰을 설정해야 합니다"
        }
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
    fun localMessageVendorClient(
        @Value("\${notification.alimtalk.base-url:http://127.0.0.1:18085}") baseUrl: String,
        objectMapper: ObjectMapper,
    ): AlimtalkMessageVendorClient {
        return AlimtalkMessageVendorClient(baseUrl, objectMapper)
    }

    @Bean
    fun notificationSendLimiter(
        redis: StringRedisTemplate,
        @Value("\${notification.send-rate-limit-per-second}") limitPerSecond: Int,
    ): RedisNotificationSendLimiter {
        return RedisNotificationSendLimiter(redis, limitPerSecond)
    }

    @Bean
    fun retryPolicy(notificationProperties: NotificationProperties): RetryPolicy {
        return RetryPolicy(notificationProperties.maxAttempts)
    }
}
