package com.commerce.notification.presentation.api.dto

import com.commerce.notification.application.dto.NotificationResult
import com.commerce.notification.domain.NotificationStatus

data class NotificationResponse(
    val id: Long,
    val orderId: Long,
    val type: String,
    val message: String,
    val status: String,
) {
    companion object {
        fun from(result: NotificationResult): NotificationResponse {
            return NotificationResponse(
                id = result.id,
                orderId = result.orderId,
                type = result.eventType,
                message = result.message,
                status = if (result.status == NotificationStatus.ACCEPTED) "SENT" else result.status.name,
            )
        }
    }
}
