package com.daon.commerce.order.outbox.domain

enum class RejectKind {
    BAD_REQUEST,
    NOT_FOUND,
    CONFLICT,
    UNPROCESSABLE,
}
