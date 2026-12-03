package com.commerce.notification.infra.sender

interface MessageVendorClient {
    fun send(userId: Long, message: String): String
}
