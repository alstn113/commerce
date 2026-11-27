package com.daon.commerce.order.outbox.domain.event

import java.time.Instant

sealed class OrderEvent {
    data class Paid(
        val paidAmount: Long,
        val discountAmount: Long,
        val paidAt: Instant,
        val items: List<OrderEventItem>?,
    ) : OrderEvent()

    data object PaymentFailed : OrderEvent()

    data class PartiallyCanceled(
        val refundAmount: Long,
        val canceledUnits: Int,
        val paidAt: Instant?,
        val items: List<OrderEventItem>?,
    ) : OrderEvent()

    data class Canceled(
        val refundAmount: Long,
        val reason: String,
        val paidAt: Instant?,
        val items: List<OrderEventItem>?,
    ) : OrderEvent()

    data object Expired : OrderEvent()

    data object Superseded : OrderEvent() {
        val reason = "SUPERSEDED"
    }

    data class CouponCompensated(
        val couponId: Long,
        val expiresAt: String,
    ) : OrderEvent()
}
