package com.commerce.notification.application

import java.time.Duration

fun interface NotificationSendLimiter {
    fun reserveOrRetryAfter(): Duration?
}
