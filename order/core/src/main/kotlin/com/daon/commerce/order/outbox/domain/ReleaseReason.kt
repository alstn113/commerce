package com.daon.commerce.order.outbox.domain

enum class ReleaseReason {
    EXPIRED_UNPAID,
    PAYMENT_FAILED,
    APPROVAL_CANCELED,
}
