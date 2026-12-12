package com.commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce")
data class CommerceProperties(
    val couponBaseUrl: String,
    val payLimit: Duration,
    val reservationLimit: Duration = Duration.ofMinutes(30),
    val checkoutTtl: Duration = Duration.ofMinutes(30),
    val payingReconcileAfter: Duration,
    val unknownReconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val relayLease: Duration = Duration.ofSeconds(30),
    val internalServiceToken: String,
) {
    init {
        require(internalServiceToken.isNotBlank()) { "commerce.internal-service-token을 설정해야 합니다" }
    }
}
