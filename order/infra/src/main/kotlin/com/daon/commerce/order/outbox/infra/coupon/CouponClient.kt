package com.daon.commerce.order.outbox.infra.coupon

import com.daon.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import org.springframework.http.ResponseEntity

interface CouponClient {
    fun post(
        path: String,
        body: Any,
    ): ResponseEntity<CouponUsageResponse>
}
