package com.daon.commerce.order.outbox.infra.persistence.entity

enum class OutboxStatus {
    PENDING,
    SENDING,
    DONE,
    FAILED,
}
