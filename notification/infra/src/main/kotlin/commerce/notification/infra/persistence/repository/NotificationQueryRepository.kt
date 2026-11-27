package commerce.notification.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.notification.domain.NotificationStatus
import commerce.notification.infra.persistence.entity.QNotificationEntity
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class NotificationQueryRepository(private val query: JPAQueryFactory) {
    private val n = QNotificationEntity.notificationEntity

    fun lease(ids: List<Long>, token: String, until: Instant): Long =
        query.update(n)
            .set(n.status, NotificationStatus.SENDING)
            .set(n.leaseToken, token)
            .set(n.leaseUntil, until)
            .where(n.id.`in`(ids))
            .execute()

    fun markSent(id: Long, token: String, now: Instant): Long =
        query.update(n)
            .set(n.status, NotificationStatus.SENT)
            .set(n.attempts, n.attempts.add(1))
            .set(n.sentAt, now)
            .setNull(n.leaseToken)
            .where(n.id.eq(id), n.leaseToken.eq(token))
            .execute()

    fun markFailed(id: Long, token: String, status: NotificationStatus, nextAttemptAt: Instant, error: String): Long =
        query.update(n)
            .set(n.status, status)
            .set(n.attempts, n.attempts.add(1))
            .set(n.nextAttemptAt, nextAttemptAt)
            .set(n.lastError, error)
            .setNull(n.leaseToken)
            .where(n.id.eq(id), n.leaseToken.eq(token))
            .execute()
}
