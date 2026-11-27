package com.daon.commerce.notification.application.dto

data class NotificationResult(
    val id: Long,
    val orderId: Long,
    val type: String,
    val message: String,
    val status: String,
)
