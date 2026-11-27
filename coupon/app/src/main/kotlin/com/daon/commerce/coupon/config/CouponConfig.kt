package com.daon.commerce.coupon.config

import com.daon.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import com.daon.commerce.coupon.usage.application.dto.UsageReply
import com.fasterxml.jackson.annotation.JsonInclude
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Clock
import java.time.Duration

@Configuration
class CouponConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    fun waitingRoomPolicy(
        @Value("\${coupon.first-come.admit-per-second:500}") admitPerSecond: Int,
        @Value("\${coupon.first-come.pass-seconds:60}") passSeconds: Long,
    ): WaitingRoomPolicy {
        return WaitingRoomPolicy(admitPerSecond = admitPerSecond, passFor = Duration.ofSeconds(passSeconds))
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
