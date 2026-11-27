package com.daon.commerce.order.outbox.infra.persistence.entity

enum class OrderEventStatus {
    PENDING,
    SENDING,
    PUBLISHED,
}
