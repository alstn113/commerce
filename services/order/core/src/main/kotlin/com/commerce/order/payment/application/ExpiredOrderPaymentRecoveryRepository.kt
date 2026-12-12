package com.commerce.order.payment.application

import com.commerce.order.payment.application.dto.ExpiredOrderPaymentRecovery
import java.time.Instant

interface ExpiredOrderPaymentRecoveryRepository {
    fun enqueue(attemptId: String, orderId: Long, now: Instant)

    fun find(attemptId: String): ExpiredOrderPaymentRecovery?

    fun findDue(now: Instant, limit: Int): List<ExpiredOrderPaymentRecovery>

    fun claim(recovery: ExpiredOrderPaymentRecovery, now: Instant, nextCheckAt: Instant): Boolean

    fun deferMissing(
        attemptId: String,
        leaseUntil: Instant,
        nextCheckAt: Instant,
        missingChecks: Int,
    ): Boolean

    fun recordApproval(attemptId: String, now: Instant, expedite: Boolean = true)

    fun complete(attemptId: String)
}
