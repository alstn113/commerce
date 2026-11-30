package com.commerce.order.outbox.infra.persistence.entity

enum class CouponCommandStatus {
    PENDING,
    SENDING,
    DONE,
    FAILED,
}
