package com.daon.commerce.system.support

import com.daon.commerce.coupon.usage.application.UsageResultPublisher
import com.daon.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import java.util.concurrent.atomic.AtomicInteger

class FaultyUsageResultPublisher(private val usageResultPublisher: UsageResultPublisher) : UsageResultPublisher {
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
        usageResultPublisher.publish(command)
    }
}
