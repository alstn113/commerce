package com.daon.commerce.notification.infra.sender

interface MessageVendor {
    fun send(
        userId: Long,
        message: String,
        idempotencyKey: String,
    )
}
