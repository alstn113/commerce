package com.daon.commerce.order.outbox.infra.persistence.repository

import com.daon.commerce.order.outbox.infra.persistence.entity.OutboxStatus
import com.daon.commerce.order.outbox.infra.persistence.entity.QOutboxEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class OutboxQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val entry = QOutboxEntity.outboxEntity

    fun awaitResult(
        id: Long,
        token: String,
        resultDeadline: Instant,
    ): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.attempts, entry.attempts.add(1))
            .set(entry.leaseUntil, resultDeadline)
            .where(entry.id.eq(id), entry.status.eq(OutboxStatus.SENDING), entry.leaseToken.eq(token))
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
            .set(entry.status, OutboxStatus.PENDING)
            .set(entry.attempts, entry.attempts.add(1))
            .set(entry.nextAttemptAt, nextAttemptAt)
            .set(entry.lastResult, why)
            .setNull(entry.leaseToken)
            .where(entry.id.eq(id), entry.status.eq(OutboxStatus.SENDING), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }

    fun fail(
        id: Long,
        token: String,
        result: String,
    ): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, OutboxStatus.FAILED)
            .set(entry.lastResult, result)
            .setNull(entry.leaseToken)
            .where(entry.id.eq(id), entry.status.eq(OutboxStatus.SENDING), entry.leaseToken.eq(token))
            .execute()
        return updated == 1L
    }

    fun finish(
        id: Long,
        orderId: Long,
        usageId: String,
        command: String,
        status: OutboxStatus,
        result: String,
    ): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, status)
            .set(entry.lastResult, result)
            .setNull(entry.leaseToken)
            .where(
                entry.id.eq(id),
                entry.orderId.eq(orderId),
                entry.usageId.eq(usageId),
                entry.command.eq(command),
                entry.status.`in`(OutboxStatus.SENDING, OutboxStatus.PENDING),
            ).execute()
        return updated == 1L
    }

    fun postpone(
        id: Long,
        orderId: Long,
        usageId: String,
        command: String,
        nextAttemptAt: Instant,
        why: String,
    ): Boolean {
        val updated = queryFactory
            .update(entry)
            .set(entry.status, OutboxStatus.PENDING)
            .set(entry.nextAttemptAt, nextAttemptAt)
            .set(entry.lastResult, why)
            .setNull(entry.leaseToken)
            .where(
                entry.id.eq(id),
                entry.orderId.eq(orderId),
                entry.usageId.eq(usageId),
                entry.command.eq(command),
                entry.status.eq(OutboxStatus.SENDING),
            ).execute()
        return updated == 1L
    }

    fun attemptsOf(id: Long): Int? {
        return queryFactory
            .select(entry.attempts)
            .from(entry)
            .where(entry.id.eq(id))
            .fetchOne()
    }
}
