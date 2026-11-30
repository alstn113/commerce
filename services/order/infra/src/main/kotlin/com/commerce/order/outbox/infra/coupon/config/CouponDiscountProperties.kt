package com.commerce.order.outbox.infra.coupon.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("commerce.coupon-discount")
data class CouponDiscountProperties(val concurrency: Int = 20) {
    init {
        require(concurrency >= 1) { "commerce.coupon-discount.concurrency는 1 이상이어야 합니다" }
    }
}
