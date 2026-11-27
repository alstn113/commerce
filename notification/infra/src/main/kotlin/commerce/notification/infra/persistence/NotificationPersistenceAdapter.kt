package commerce.notification.infra.persistence

import commerce.notification.application.dto.PendingNotification
import commerce.notification.application.port.NotificationRepository
import commerce.notification.domain.NotificationStatus
import commerce.notification.domain.OrderEvent
import commerce.notification.infra.persistence.entity.NotificationEntity
import commerce.notification.infra.persistence.repository.NotificationJpaRepository
import commerce.notification.infra.persistence.repository.NotificationQueryRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class NotificationPersistenceAdapter(
    private val jpa: NotificationJpaRepository,
    private val query: NotificationQueryRepository,
) : NotificationRepository {
    @Transactional
    override fun insert(e: OrderEvent, message: String, now: Instant) {
        jpa.save(NotificationEntity.from(e, message, now))
    }

    // 집은 행은 조건부 UPDATE 전 상태로 1차 캐시에 남으므로, 갱신 전에 값으로 바꿔 돌려줍니다.
    @Transactional
    override fun claim(limit: Int, now: Instant, leaseUntil: Instant, token: String): List<PendingNotification> {
        val expired = jpa.lockExpiredLeases(now, limit)
        val rows = (expired + jpa.lockDuePending(now, limit - expired.size)).map { it.toPending() }
        if (rows.isNotEmpty()) query.lease(rows.map { it.id }, token, leaseUntil)
        return rows
    }

    @Transactional
    override fun markSent(id: Long, token: String, now: Instant) = query.markSent(id, token, now) == 1L

    @Transactional
    override fun markFailed(id: Long, token: String, status: NotificationStatus, nextAttemptAt: Instant, error: String) =
        query.markFailed(id, token, status, nextAttemptAt, error) == 1L

    @Transactional(readOnly = true)
    override fun listByUser(userId: Long) = jpa.findByUserIdOrderById(userId).map { it.toView() }

    @Transactional
    override fun purgeFinished(before: Instant, limit: Int) = jpa.purgeFinished(before, limit)
}
