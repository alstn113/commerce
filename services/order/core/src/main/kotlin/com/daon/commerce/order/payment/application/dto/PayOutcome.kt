package com.daon.commerce.order.payment.application.dto

enum class PayOutcome {
    READY,
    PAID,
    PAYMENT_UNKNOWN,
    CARD_DECLINED,
    ATTEMPT_NOT_READY,
    AMOUNT_TAMPERED,
    ORDER_EXPIRED,
    COUPON_REFUSED,
    COUPON_UNAVAILABLE,
    PG_UNAVAILABLE,
    AMOUNT_TOO_SMALL,
}
