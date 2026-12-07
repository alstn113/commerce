package com.commerce.notification.application

interface MessageSender {
    fun send(userId: Long, message: String, idempotencyKey: String): String
}
