package com.daon.commerce.order.outbox.domain

enum class CouponCommandType(val column: String) {
    CONFIRM("confirm"),
    RELEASE("release"),
    RESTORE("restore"),
}
