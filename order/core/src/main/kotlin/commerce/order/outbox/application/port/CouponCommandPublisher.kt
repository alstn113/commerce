package commerce.order.outbox.application.port

import commerce.order.outbox.domain.CouponCommand

interface CouponCommandPublisher {
    fun publish(
        commandId: Long,
        orderId: Long,
        usageId: String,
        command: CouponCommand,
    )
}
