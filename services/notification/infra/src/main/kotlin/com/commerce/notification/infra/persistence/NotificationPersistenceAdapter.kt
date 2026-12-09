package com.commerce.notification.infra.persistence

import com.commerce.notification.application.NotificationRepository
import com.commerce.notification.application.dto.NotificationResult
import com.commerce.notification.application.dto.PendingNotification
import com.commerce.notification.domain.NotificationStatus
import com.commerce.notification.domain.OrderEvent
import com.commerce.notification.infra.persistence.repository.NotificationJpaRepository
import com.commerce.notification.infra.persistence.repository.NotificationQueryRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class NotificationPersistenceAdapter(
    private val notificationJpaRepository: NotificationJpaRepository,
    private val notificationQueryRepository: NotificationQueryRepository,
) : NotificationRepository {
    @Transactional
    override fun insertIfAbsent(event: OrderEvent, message: String, now: Instant) {
        notificationJpaRepository.insertIfAbsent(
            eventId = event.eventId,
            userId = event.userId,
            orderId = event.orderId,
            eventType = event.type,
            message = message,
            occurredAt = event.occurredAt,
            now = now,
        )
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
        val (uncertain, recoverable) = expiredLeases.partition { entity -> entity.status == NotificationStatus.SENDING }
        uncertain.forEach { entity ->
            entity.status = NotificationStatus.UNKNOWN
            entity.lastError = "SEND_LEASE_EXPIRED"
            entity.leaseToken = null
            entity.leaseUntil = null
            entity.attempts++
        }
        val claimed = (recoverable + duePending).map { entity -> entity.toPending() }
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
    override fun startSending(id: Long, token: String, now: Instant): Boolean {
        return notificationQueryRepository.startSending(id, token, now) == 1L
    }

    @Transactional
    override fun markProviderAccepted(
        id: Long,
        token: String,
        now: Instant,
        messageId: String,
    ): Boolean {
        return notificationQueryRepository.markProviderAccepted(
            id = id,
            token = token,
            now = now,
            messageId = messageId,
        ) == 1L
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
    override fun postpone(id: Long, token: String, nextAttemptAt: Instant): Boolean {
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
    override fun purgeFinished(before: Instant, limit: Int): Int {
        return notificationJpaRepository.purgeFinished(before, limit)
    }
}
