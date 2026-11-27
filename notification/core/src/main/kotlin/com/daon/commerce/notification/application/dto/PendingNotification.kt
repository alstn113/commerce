package com.daon.commerce.notification.application.dto

import java.time.Instant

data class PendingNotification(
    val id: Long,
    val userId: Long,
    val message: String,
    val attempts: Int,
    val occurredAt: Instant? = null,
)
