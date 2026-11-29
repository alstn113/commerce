package com.daon.commerce.notification.application

interface MessageSender {
    fun send(userId: Long, message: String, idempotencyKey: String)
}
