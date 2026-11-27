package com.daon.commerce.notification.application

import com.daon.commerce.notification.application.dto.PendingNotification
import com.daon.commerce.notification.application.exception.MessageVendorUnavailableException
import com.daon.commerce.notification.application.port.MessageSenderPort
import com.daon.commerce.notification.application.port.NotificationRepository
import com.daon.commerce.notification.domain.NotificationStatus
import com.daon.commerce.notification.domain.RetryPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.util.UUID

@Service
class DispatchNotificationsService(
    private val notificationRepository: NotificationRepository,
    private val messageSenderPort: MessageSenderPort,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
    private val retryPolicy: RetryPolicy,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val token = UUID.randomUUID().toString()
        val leaseUntil = clock.instant().plus(LEASE)
        val claimed = transactionTemplate.execute {
            notificationRepository.claim(
                limit = BATCH_SIZE,
                now = clock.instant(),
                leaseUntil = leaseUntil,
                token = token,
            )
        } ?: emptyList()
        for (notification in claimed) {
            if (clock.instant().plus(SEND_TIMEOUT).isAfter(leaseUntil)) {
                break
            }
            if (RetryPolicy.isExpired(notification.occurredAt, clock.instant())) {
                dropExpired(notification, token)
                continue
            }
            dispatch(notification, token)
        }
        return claimed.size
    }

    private fun dropExpired(
        notification: PendingNotification,
        token: String,
    ) {
        val now = clock.instant()
        log.warn(
            "notification {} dropped: {} old, not sent",
            notification.id,
            Duration.between(notification.occurredAt, now),
        )
        notificationRepository.markFailed(
            id = notification.id,
            token = token,
            status = NotificationStatus.DEAD,
            nextAttemptAt = now,
            error = EXPIRED_ERROR,
        )
    }

    private fun dispatch(
        notification: PendingNotification,
        token: String,
    ) {
        val failure = try {
            messageSenderPort.send(
                userId = notification.userId,
                message = notification.message,
                idempotencyKey = "notification-${notification.id}",
            )
            null
        } catch (exception: MessageVendorUnavailableException) {
            postpone(notification, token)
            return
        } catch (exception: Exception) {
            exception
        }
        val recorded = if (failure == null) {
            notificationRepository.markSent(id = notification.id, token = token, now = clock.instant())
        } else {
            markFailed(notification = notification, token = token, error = failure.message ?: UNKNOWN_ERROR)
        }
        if (!recorded) {
            log.warn(
                "notification {} lease lost before recording (sent={}): another dispatcher may send it again",
                notification.id,
                failure == null,
            )
        }
    }

    private fun postpone(
        notification: PendingNotification,
        token: String,
    ) {
        notificationRepository.postpone(
            id = notification.id,
            token = token,
            nextAttemptAt = clock.instant().plus(RetryPolicy.backoff(notification.attempts)),
        )
    }

    private fun markFailed(
        notification: PendingNotification,
        token: String,
        error: String,
    ): Boolean {
        val next = retryPolicy.afterFailure(notification.attempts)
        if (next == NotificationStatus.DEAD) {
            log.error(
                "ALERT notification {} dead after {} attempts: {}",
                notification.id,
                notification.attempts + 1,
                error,
            )
        }
        return notificationRepository.markFailed(
            id = notification.id,
            token = token,
            status = next,
            nextAttemptAt = clock.instant().plus(RetryPolicy.backoff(notification.attempts)),
            error = error.take(LAST_ERROR_MAX_LENGTH),
        )
    }

    companion object {
        const val BATCH_SIZE = 50
        const val LAST_ERROR_MAX_LENGTH = 200
        const val EXPIRED_ERROR = "STALE"
        const val UNKNOWN_ERROR = "error"
        val LEASE: Duration = Duration.ofSeconds(30)
        val SEND_TIMEOUT: Duration = Duration.ofSeconds(5)
    }
}
