package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.usage.application.dto.PublishUsageResultCommand

interface UsageResultPublisher {
    fun publish(command: PublishUsageResultCommand)
}
