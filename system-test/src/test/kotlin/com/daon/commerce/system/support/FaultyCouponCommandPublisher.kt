package com.daon.commerce.system.support

import com.daon.commerce.order.outbox.application.port.CouponCommandPublishPort
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.CouponCommandType
import java.util.concurrent.ConcurrentLinkedQueue

class FaultyCouponCommandPublisher(
    private val couponCommandPublishPort: CouponCommandPublishPort,
) : CouponCommandPublishPort {
    private val failures = ConcurrentLinkedQueue<CouponCommandType>()

    @Volatile var beforeOnce: Pair<CouponCommandType, () -> Unit>? = null

    fun fail(type: CouponCommandType): Boolean {
        return failures.add(type)
    }

    fun reset() {
        failures.clear()
        beforeOnce = null
    }

    override fun publish(
        commandId: Long,
        orderId: Long,
        usageId: String,
        command: CouponCommand,
    ) {
        val pending = beforeOnce
        if (pending != null && pending.first == command.type) {
            beforeOnce = null
            pending.second()
        }
        if (failures.remove(command.type)) {
            throw IllegalStateException("broker unavailable")
        }
        couponCommandPublishPort.publish(
            commandId = commandId,
            orderId = orderId,
            usageId = usageId,
            command = command,
        )
    }
}
