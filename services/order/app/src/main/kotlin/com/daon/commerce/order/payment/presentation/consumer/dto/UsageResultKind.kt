package com.daon.commerce.order.payment.presentation.consumer.dto

enum class UsageResultKind {
    DONE,
    RETRY,
    BAD_REQUEST,
    NOT_FOUND,
    CONFLICT,
    UNPROCESSABLE,
}
