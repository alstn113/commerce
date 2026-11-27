package com.daon.commerce.coupon.usage.application.port

import com.daon.commerce.coupon.usage.application.dto.PublishUsageResultCommand

interface UsageResultPublishPort {
    fun publish(command: PublishUsageResultCommand)
}
