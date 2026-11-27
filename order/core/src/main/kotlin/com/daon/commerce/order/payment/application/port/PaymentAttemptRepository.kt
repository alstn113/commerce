package com.daon.commerce.order.payment.application.port

import com.daon.commerce.order.payment.application.dto.StuckAttempt
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.InternalPayment
import com.daon.commerce.order.payment.domain.PaymentAttempt
import java.time.Instant

interface PaymentAttemptRepository {
    fun create(
        id: String,
        orderId: Long,
        userCouponId: Long?,
        usageId: String?,
        now: Instant,
    )

    fun openAttempts(orderId: Long): List<PaymentAttempt>

    fun attemptsOf(
        orderId: Long,
        statuses: Set<AttemptStatus>,
    ): List<PaymentAttempt>

    fun lock(id: String): PaymentAttempt?

    fun find(id: String): PaymentAttempt?

    fun move(
        id: String,
        from: Set<AttemptStatus>,
        to: AttemptStatus,
        now: Instant,
    ): Boolean

    fun ready(
        id: String,
        discount: Long,
        amount: Long,
        now: Instant,
    ): Boolean

    fun startPaying(
        id: String,
        paymentKey: String,
        now: Instant,
    )

    fun findStuck(
        updatedBefore: Instant,
        limit: Int,
    ): List<StuckAttempt>

    fun touch(
        id: String,
        now: Instant,
    ): Boolean

    fun revertUnsent(
        id: String,
        untouchedBefore: Instant,
        now: Instant,
    ): Boolean

    fun moveByUsage(
        usageId: String,
        from: AttemptStatus,
        to: AttemptStatus,
        now: Instant,
    )

    fun approve(
        id: String,
        from: AttemptStatus,
        now: Instant,
    ): Boolean

    fun ledger(id: String): InternalPayment?

    fun ledgers(ids: Collection<String>): Map<String, InternalPayment>

    fun findApprovedBetween(
        from: Instant,
        to: Instant,
    ): List<String>

    fun findCanceledBetween(
        from: Instant,
        to: Instant,
    ): List<String>

    fun netBetween(
        id: String,
        from: Instant,
        to: Instant,
    ): Long
}
