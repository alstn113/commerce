package com.commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce")
data class CommerceProperties(
    val couponBaseUrl: String,
    val payLimit: Duration,
    val checkoutTtl: Duration = Duration.ofMinutes(30),
    val reconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val jobsEnabled: Boolean,
    val fakePgLatency: Duration = Duration.ZERO,
    val relayWorkers: Int = 1,
    val relayLease: Duration = Duration.ofSeconds(30),
    val jobInterval: Duration = Duration.ofSeconds(10),
    val jobLockAtLeast: Duration = Duration.ofSeconds(5),
    val internalServiceToken: String,
) {
    init {
        require(internalServiceToken.isNotBlank()) { "commerce.internal-service-token을 설정해야 합니다" }
    }
}
