package com.commerce.order.outbox.infra.coupon

import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import org.springframework.http.ResponseEntity

interface CouponClient {
    fun post(path: String, body: Any): ResponseEntity<CouponUsageResponse>

    fun getDiscounts(path: String): ResponseEntity<CouponDiscountsResponse>
}
