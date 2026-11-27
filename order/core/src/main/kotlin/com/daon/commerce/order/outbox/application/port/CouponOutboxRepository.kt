package com.daon.commerce.order.outbox.application.port

import com.daon.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.CouponCommandType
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

    fun awaitResult(
        id: Long,
        token: String,
        resultDeadline: Instant,
    ): Boolean

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean

    fun fail(
        id: Long,
        token: String,
        result: String,
    ): Boolean

    fun finish(
        id: Long,
        orderId: Long,
        usageId: String,
        type: CouponCommandType,
        done: Boolean,
        result: String,
    ): Boolean

    fun postpone(
        id: Long,
        orderId: Long,
        usageId: String,
        type: CouponCommandType,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean

    fun attemptsOf(id: Long): Int?
}
