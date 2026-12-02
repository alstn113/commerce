package com.commerce.order.outbox.application

import com.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.CouponCommandReference
import java.time.Instant

interface CouponOutboxRepository {
    fun enqueue(
        orderId: Long,
        usageId: String,
        command: CouponCommand,
        now: Instant,
    )

    fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<ClaimedCouponCommand>

    fun awaitResult(id: Long, token: String, resultDeadline: Instant): Boolean

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean

    fun fail(id: Long, token: String, result: String): Boolean

    fun finish(reference: CouponCommandReference, done: Boolean, result: String): Boolean

    fun postpone(reference: CouponCommandReference, nextAttemptAt: Instant, why: String): Boolean

    fun attemptsOf(id: Long): Int?

    fun purgeClosed(before: Instant, limit: Int): Int
}
