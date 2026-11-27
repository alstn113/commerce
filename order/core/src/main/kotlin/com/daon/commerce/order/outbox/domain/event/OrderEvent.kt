package com.daon.commerce.order.outbox.domain.event

sealed class OrderEvent {
    data class Paid(
        val paidAmount: Long,
        val discountAmount: Long,
    ) : OrderEvent()

    data object PaymentFailed : OrderEvent()

    data class PartiallyCanceled(
        val refundAmount: Long,
        val canceledUnits: Int,
    ) : OrderEvent()

    data class Canceled(
        val refundAmount: Long,
        val reason: String,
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
