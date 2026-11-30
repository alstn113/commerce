package com.daon.commerce.coupon.usage.application.dto

enum class UsageOutcome(val failure: Boolean) {
    RESERVED(failure = false),
    CONFIRMED(failure = false),
    RELEASED(failure = false),
    RESTORED(failure = false),
    NOT_RESTORED(failure = false),
    COMPENSATED(failure = false),
    BAD_SEQ(failure = true),
    BAD_USAGE_ID(failure = true),
    USAGE_NOT_FOUND(failure = true),
    COUPON_NOT_FOUND(failure = true),
    NO_RESERVATION(failure = true),
    ALREADY_CONFIRMED(failure = true),
    USAGE_CLOSED(failure = true),
    COUPON_HELD(failure = true),
    COUPON_EXPIRED(failure = true),
    MIN_ORDER_AMOUNT_NOT_MET(failure = true),
    AMOUNT_MISMATCH(failure = true),
    IDEMPOTENCY_MISMATCH(failure = true),
    CONFIRM_PENDING(failure = true),
}
