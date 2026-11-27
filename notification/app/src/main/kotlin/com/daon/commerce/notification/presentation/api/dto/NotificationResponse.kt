package com.daon.commerce.notification.presentation.api.dto

import com.daon.commerce.notification.application.dto.NotificationResult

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
                type = result.type,
                message = result.message,
                status = result.status,
            )
        }
    }
}
