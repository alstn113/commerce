package com.daon.commerce.coupon.usage.domain

enum class UsageStatus {
    RESERVED,
    CONFIRMED,
    CONFIRM_REJECTED,
    RELEASED,
    RESTORED,
    NOT_RESTORED,
    COMPENSATED,
    ;

    val closed: Boolean
        get() {
            return this in setOf(RELEASED, RESTORED, NOT_RESTORED, COMPENSATED)
        }
}
