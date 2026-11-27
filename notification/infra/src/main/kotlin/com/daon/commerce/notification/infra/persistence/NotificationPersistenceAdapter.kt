package com.daon.commerce.notification.infra.persistence

import com.daon.commerce.notification.application.dto.NotificationResult
import com.daon.commerce.notification.application.dto.PendingNotification
import com.daon.commerce.notification.application.port.NotificationRepository
import com.daon.commerce.notification.domain.NotificationStatus
import com.daon.commerce.notification.domain.OrderEvent
import com.daon.commerce.notification.infra.persistence.entity.NotificationEntity
import com.daon.commerce.notification.infra.persistence.repository.NotificationJpaRepository
import com.daon.commerce.notification.infra.persistence.repository.NotificationQueryRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class NotificationPersistenceAdapter(
    private val notificationJpaRepository: NotificationJpaRepository,
    private val notificationQueryRepository: NotificationQueryRepository,
) : NotificationRepository {
    @Transactional
    override fun insert(
        event: OrderEvent,
        message: String,
        now: Instant,
    ) {
        notificationJpaRepository.save(NotificationEntity.from(event = event, message = message, now = now))
    }

    @Transactional
    override fun claim(
        limit: Int,
        now: Instant,
        leaseUntil: Instant,
        token: String,
    ): List<PendingNotification> {
        val expiredLeases = notificationJpaRepository.lockExpiredLeases(now, limit)
        val duePending = notificationJpaRepository.lockDuePending(now, limit - expiredLeases.size)
        val claimed = (expiredLeases + duePending).map { entity -> entity.toPending() }
        if (claimed.isNotEmpty()) {
            notificationQueryRepository.lease(
                ids = claimed.map { notification -> notification.id },
                token = token,
                until = leaseUntil,
            )
        }
        return claimed
    }

    @Transactional
    override fun markSent(
        id: Long,
        token: String,
        now: Instant,
    ): Boolean {
        return notificationQueryRepository.markSent(id = id, token = token, now = now) == 1L
    }

    @Transactional
    override fun markFailed(
        id: Long,
        token: String,
        status: NotificationStatus,
        nextAttemptAt: Instant,
        error: String,
    ): Boolean {
        val updated = notificationQueryRepository.markFailed(
            id = id,
            token = token,
            status = status,
            nextAttemptAt = nextAttemptAt,
            error = error,
        )
        return updated == 1L
    }

    @Transactional
    override fun postpone(
        id: Long,
        token: String,
        nextAttemptAt: Instant,
    ): Boolean {
        val updated = notificationQueryRepository.postpone(
            id = id,
            token = token,
            nextAttemptAt = nextAttemptAt,
        )
        return updated == 1L
    }

    @Transactional(readOnly = true)
    override fun listByUser(userId: Long): List<NotificationResult> {
        return notificationJpaRepository.findByUserIdOrderById(userId).map { entity -> entity.toResult() }
    }

    @Transactional
    override fun purgeFinished(
        before: Instant,
        limit: Int,
    ): Int {
        return notificationJpaRepository.purgeFinished(before, limit)
    }
}
