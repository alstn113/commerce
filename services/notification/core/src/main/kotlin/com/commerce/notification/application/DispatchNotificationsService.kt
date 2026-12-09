package com.commerce.notification.application

import com.commerce.notification.application.dto.PendingNotification
import com.commerce.notification.application.exception.BaseException
import com.commerce.notification.application.exception.MessageRejectedException
import com.commerce.notification.application.exception.MessageSendFailedException
import com.commerce.notification.application.exception.MessageVendorUnavailableException
import com.commerce.notification.domain.NotificationStatus
import com.commerce.notification.domain.RetryPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.util.UUID

@Service
class DispatchNotificationsService(
    private val notificationRepository: NotificationRepository,
    private val messageSender: MessageSender,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
    private val retryPolicy: RetryPolicy,
    private val sendLimiter: NotificationSendLimiter,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val leaseToken = UUID.randomUUID().toString()
        val leaseUntil = clock.instant().plus(LEASE)
        val claimedNotifications = transactionTemplate.execute {
            notificationRepository.claim(
                limit = BATCH_SIZE,
                now = clock.instant(),
                leaseUntil = leaseUntil,
                token = leaseToken,
            )
        }
        for (notification in claimedNotifications) {
            if (clock.instant().plus(SEND_TIMEOUT).isAfter(leaseUntil)) {
                break
            }
            if (RetryPolicy.isExpired(notification.occurredAt, clock.instant())) {
                dropExpired(notification, leaseToken)
                continue
            }
            dispatch(notification, leaseToken)
        }
        return claimedNotifications.size
    }

    private fun dropExpired(notification: PendingNotification, leaseToken: String) {
        val now = clock.instant()
        log.warn(
            "notification {} dropped: {} old, not sent",
            notification.id,
            Duration.between(notification.occurredAt, now),
        )
        notificationRepository.markFailed(
            id = notification.id,
            token = leaseToken,
            status = NotificationStatus.DEAD,
            nextAttemptAt = now,
            error = EXPIRED_ERROR,
        )
    }

    private fun dispatch(notification: PendingNotification, leaseToken: String) {
        val retryAfter = sendLimiter.reserveOrRetryAfter()
        if (retryAfter != null) {
            postpone(notification, leaseToken, retryAfter)
            return
        }
        if (!notificationRepository.startSending(notification.id, leaseToken, clock.instant())) {
            return
        }
        val messageId = try {
            messageSender.send(
                userId = notification.userId,
                message = notification.message,
                idempotencyKey = notification.eventId,
            )
        } catch (ignored: MessageVendorUnavailableException) {
            postpone(notification, leaseToken, RetryPolicy.backoff(notification.attempts))
            return
        } catch (exception: Exception) {
            markFailed(notification, leaseToken, exception)
            return
        }
        val recorded = notificationRepository.markProviderAccepted(
            id = notification.id,
            token = leaseToken,
            now = clock.instant(),
            messageId = messageId,
        )
        if (!recorded) {
            log.warn("notification {} provider accepted but lease lost, messageId={}", notification.id, messageId)
        }
    }

    private fun postpone(notification: PendingNotification, leaseToken: String, delay: Duration) {
        notificationRepository.postpone(
            id = notification.id,
            token = leaseToken,
            nextAttemptAt = clock.instant().plus(delay),
        )
    }

    private fun markFailed(notification: PendingNotification, leaseToken: String, failure: Exception): Boolean {
        val next = when (failure) {
            is MessageRejectedException -> NotificationStatus.DEAD
            is MessageSendFailedException -> retryPolicy.afterFailure(notification.attempts)
            else -> NotificationStatus.UNKNOWN
        }
        val backoff = RetryPolicy.backoff(notification.attempts)
        val delay = maxOf(backoff, (failure as? MessageSendFailedException)?.retryAfter ?: Duration.ZERO)
        if (next == NotificationStatus.DEAD || next == NotificationStatus.UNKNOWN) {
            log.error(
                "ALERT notification {} status {} after {} attempts: {}",
                notification.id,
                next,
                notification.attempts + 1,
                failure.javaClass.simpleName,
            )
        }
        return notificationRepository.markFailed(
            id = notification.id,
            token = leaseToken,
            status = next,
            nextAttemptAt = clock.instant().plus(delay),
            error = (failure as? BaseException)?.message?.take(LAST_ERROR_MAX_LENGTH) ?: UNKNOWN_ERROR,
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
