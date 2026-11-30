package com.commerce.coupon.usage.application

import com.commerce.coupon.usage.application.dto.PublishUsageResultCommand

interface UsageResultPublisher {
    fun publish(command: PublishUsageResultCommand)
}
