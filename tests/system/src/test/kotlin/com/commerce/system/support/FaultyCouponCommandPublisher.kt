package com.commerce.system.support

import com.commerce.order.outbox.application.CouponCommandPublisher
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.CouponCommandType
import java.util.concurrent.ConcurrentLinkedQueue

class FaultyCouponCommandPublisher(private val couponCommandPublisher: CouponCommandPublisher) :
    CouponCommandPublisher {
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
        couponCommandPublisher.publish(
            commandId = commandId,
            orderId = orderId,
            usageId = usageId,
            command = command,
        )
    }
}
