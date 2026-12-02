package com.commerce.order.outbox.infra.coupon

import com.commerce.order.outbox.infra.coupon.dto.CouponDiscountsResponse
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import com.commerce.order.outbox.infra.coupon.dto.ReserveCouponRequest
import org.springframework.http.ResponseEntity

interface CouponClient {
    fun reserve(userCouponId: Long, request: ReserveCouponRequest): ResponseEntity<CouponUsageResponse>

    fun getDiscounts(userId: Long, orderAmount: Long): ResponseEntity<CouponDiscountsResponse>
}
