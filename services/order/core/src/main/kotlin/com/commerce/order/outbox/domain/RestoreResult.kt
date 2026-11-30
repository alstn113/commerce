package com.commerce.order.outbox.domain

enum class RestoreResult {
    RESTORED,
    NOT_RESTORED,
    COMPENSATED,
    RELEASED,
}
