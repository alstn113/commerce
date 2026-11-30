package com.daon.commerce.notification.domain

import java.time.Instant

sealed interface OrderEventDetail {
    data class Paid(val paidAmount: Long) : OrderEventDetail

    data object PaymentFailed : OrderEventDetail

    data class PartiallyCanceled(val refundAmount: Long) : OrderEventDetail

    data class Canceled(val refundAmount: Long) : OrderEventDetail

    data object Expired : OrderEventDetail

    data class CouponCompensated(val expiresAt: Instant) : OrderEventDetail
}
