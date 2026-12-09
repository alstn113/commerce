package com.commerce.order.payment.application

import com.commerce.order.payment.application.dto.ExpiredOrderPaymentRecovery
import java.time.Instant

interface ExpiredOrderPaymentRecoveryRepository {
    fun enqueue(attemptId: String, orderId: Long, now: Instant)

    fun find(attemptId: String): ExpiredOrderPaymentRecovery?

    fun findDue(now: Instant, limit: Int): List<ExpiredOrderPaymentRecovery>

    fun claim(attemptId: String, now: Instant, nextCheckAt: Instant): Boolean

    fun recordApproval(attemptId: String, now: Instant)

    fun complete(attemptId: String)
}
