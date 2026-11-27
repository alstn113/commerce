package com.daon.commerce.system.support

import com.daon.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.daon.commerce.coupon.usage.application.port.UsageResultPublishPort
import java.util.concurrent.atomic.AtomicInteger

class FaultyUsageResultPublisher(private val usageResultPublishPort: UsageResultPublishPort) : UsageResultPublishPort {
    private val failureCounter = AtomicInteger()

    @Volatile var failing = false

    val failureCount: Int
        get() {
            return failureCounter.get()
        }

    fun reset() {
        failing = false
        failureCounter.set(0)
    }

    override fun publish(command: PublishUsageResultCommand) {
        if (failing) {
            failureCounter.incrementAndGet()
            throw IllegalStateException("broker unavailable")
        }
        usageResultPublishPort.publish(command)
    }
}
