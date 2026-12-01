package com.commerce.coupon.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("coupon.kafka.consumer-backoff")
data class ConsumerBackoffProperties(
    val initial: Duration = Duration.ofMillis(500),
    val multiplier: Double = 2.0,
    val max: Duration = Duration.ofSeconds(30),
) {
    init {
        require(initial.isPositive) { "coupon.kafka.consumer-backoff.initial은 0보다 커야 합니다" }
        require(multiplier >= 1.0) { "coupon.kafka.consumer-backoff.multiplier는 1 이상이어야 합니다" }
        require(max >= initial) { "coupon.kafka.consumer-backoff.max는 initial 이상이어야 합니다" }
    }
}
