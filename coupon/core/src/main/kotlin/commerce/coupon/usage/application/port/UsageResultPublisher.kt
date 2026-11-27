package commerce.coupon.usage.application.port

import commerce.coupon.usage.application.dto.PublishUsageResultCommand

interface UsageResultPublisher {
    fun publish(command: PublishUsageResultCommand)
}
