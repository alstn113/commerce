package com.commerce.notification.infra.persistence.repository

import com.commerce.notification.domain.NotificationStatus
import com.commerce.notification.infra.persistence.entity.QNotificationEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class NotificationQueryRepository(private val jpaQueryFactory: JPAQueryFactory) {
    private val notification = QNotificationEntity.notificationEntity

    fun lease(ids: List<Long>, token: String, until: Instant): Long {
        return jpaQueryFactory
            .update(notification)
            .set(notification.status, NotificationStatus.CLAIMED)
            .set(notification.leaseToken, token)
            .set(notification.leaseUntil, until)
            .where(notification.id.`in`(ids))
            .execute()
    }

    fun startSending(id: Long, token: String, now: Instant): Long {
        return jpaQueryFactory
            .update(notification)
            .set(notification.status, NotificationStatus.SENDING)
            .where(
                notification.id.eq(id),
                notification.status.eq(NotificationStatus.CLAIMED),
                notification.leaseToken.eq(token),
                notification.leaseUntil.gt(now),
            ).execute()
    }

    fun markProviderAccepted(
        id: Long,
        token: String,
        now: Instant,
        messageId: String,
    ): Long {
        return jpaQueryFactory
            .update(notification)
            .set(notification.status, NotificationStatus.ACCEPTED)
            .set(notification.attempts, notification.attempts.add(1))
            .set(notification.providerAcceptedAt, now)
            .set(notification.providerMessageId, messageId)
            .setNull(notification.leaseToken)
            .where(notification.id.eq(id), notification.leaseToken.eq(token))
            .execute()
    }

    fun markFailed(
        id: Long,
        token: String,
        status: NotificationStatus,
        nextAttemptAt: Instant,
        error: String,
    ): Long {
        return jpaQueryFactory
            .update(notification)
            .set(notification.status, status)
            .set(notification.attempts, notification.attempts.add(1))
            .set(notification.nextAttemptAt, nextAttemptAt)
            .set(notification.lastError, error)
            .setNull(notification.leaseToken)
            .where(notification.id.eq(id), notification.leaseToken.eq(token))
            .execute()
    }

    fun postpone(id: Long, token: String, nextAttemptAt: Instant): Long {
        return jpaQueryFactory
            .update(notification)
            .set(notification.status, NotificationStatus.PENDING)
            .set(notification.nextAttemptAt, nextAttemptAt)
            .setNull(notification.leaseToken)
            .where(notification.id.eq(id), notification.leaseToken.eq(token))
            .execute()
    }
}
