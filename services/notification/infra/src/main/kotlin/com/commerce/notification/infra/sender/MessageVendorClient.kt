package com.commerce.notification.infra.sender

interface MessageVendorClient {
    fun send(userId: Long, message: String, idempotencyKey: String): String
}
