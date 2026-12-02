package com.commerce.coupon.config

import com.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import com.commerce.coupon.usage.application.dto.UsageReply
import com.fasterxml.jackson.annotation.JsonInclude
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock
import java.time.Duration

@Configuration(proxyBeanMethods = false)
class CouponConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    fun waitingRoomPolicy(firstComeProperties: FirstComeProperties): WaitingRoomPolicy {
        return WaitingRoomPolicy(
            admitPerSecond = firstComeProperties.admitPerSecond,
            passFor = Duration.ofSeconds(firstComeProperties.passSeconds),
        )
    }

    @Bean
    fun usageReplyJsonCustomizer(): JsonMapperBuilderCustomizer {
        return JsonMapperBuilderCustomizer { builder ->
            builder.withConfigOverride(UsageReply::class.java) { override ->
                override.setInclude(JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, null))
            }
        }
    }
}
