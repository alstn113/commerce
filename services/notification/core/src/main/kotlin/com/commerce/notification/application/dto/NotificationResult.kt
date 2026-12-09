package com.commerce.notification.application.dto

import com.commerce.notification.domain.NotificationStatus

data class NotificationResult(
    val id: Long,
    val orderId: Long,
    val eventType: String,
    val message: String,
    val status: NotificationStatus,
)
