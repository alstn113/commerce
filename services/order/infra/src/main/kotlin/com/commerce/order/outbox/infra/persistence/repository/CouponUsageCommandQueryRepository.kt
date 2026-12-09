package com.commerce.order.outbox.infra.persistence.repository

import com.commerce.order.outbox.domain.CouponCommandReference
import com.commerce.order.outbox.infra.persistence.entity.CouponCommandStatus
import com.commerce.order.outbox.infra.persistence.entity.QCouponUsageCommandEntity
import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class CouponUsageCommandQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val entry = QCouponUsageCommandEntity.couponUsageCommandEntity

    fun awaitResult(id: Long, token: String, resultDeadline: Instant): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.attempts, entry.attempts.add(1))
            .set(entry.leaseUntil, resultDeadline)
            .where(entry.id.eq(id), entry.status.eq(CouponCommandStatus.SENDING), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }

    fun retry(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, CouponCommandStatus.PENDING)
            .set(entry.attempts, entry.attempts.add(1))
            .set(entry.nextAttemptAt, nextAttemptAt)
            .set(entry.lastResult, why)
            .setNull(entry.leaseToken)
            .where(entry.id.eq(id), entry.status.eq(CouponCommandStatus.SENDING), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }

    fun fail(id: Long, token: String, result: String): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, CouponCommandStatus.FAILED)
            .set(entry.lastResult, result)
            .setNull(entry.leaseToken)
            .where(entry.id.eq(id), entry.status.eq(CouponCommandStatus.SENDING), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }

    fun finish(reference: CouponCommandReference, status: CouponCommandStatus, result: String): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, status)
            .set(entry.lastResult, result)
            .setNull(entry.leaseToken)
            .where(
                matchesCommand(reference),
                entry.status.`in`(CouponCommandStatus.SENDING, CouponCommandStatus.PENDING),
            ).execute()
        return updated == 1L
    }

    fun postpone(reference: CouponCommandReference, nextAttemptAt: Instant, why: String): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, CouponCommandStatus.PENDING)
            .set(entry.nextAttemptAt, nextAttemptAt)
            .set(entry.lastResult, why)
            .setNull(entry.leaseToken)
            .where(
                matchesCommand(reference),
                entry.status.eq(CouponCommandStatus.SENDING),
            ).execute()
        return updated == 1L
    }

    private fun matchesCommand(reference: CouponCommandReference): BooleanExpression {
        return entry.id
            .eq(reference.commandId)
            .and(entry.orderId.eq(reference.orderId))
            .and(entry.usageId.eq(reference.usageId))
            .and(entry.command.eq(reference.type.column))
    }

    fun attemptsOf(id: Long): Int? {
        return queryFactory
            .select(entry.attempts)
            .from(entry)
            .where(entry.id.eq(id))
            .fetchOne()
    }
}
