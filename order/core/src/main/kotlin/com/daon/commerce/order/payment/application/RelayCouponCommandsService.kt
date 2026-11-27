package com.daon.commerce.order.payment.application

import com.daon.commerce.order.outbox.application.LEASE
import com.daon.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.daon.commerce.order.outbox.application.port.CouponCommandPublishPort
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.backoffSeconds
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.util.UUID

@Service
class RelayCouponCommandsService(
    private val couponOutboxRepository: CouponOutboxRepository,
    private val couponCommandPublishPort: CouponCommandPublishPort,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val token = UUID.randomUUID().toString()
        val claimedCommands = checkNotNull(
            transactionTemplate.execute {
                val now = clock.instant()
                couponOutboxRepository.claim(
                    limit = BATCH_SIZE,
                    now = now,
                    leaseUntil = now.plus(LEASE),
                    token = token,
                )
            },
        )
        claimedCommands.forEach { claimed -> relayOne(claimed, token) }
        return claimedCommands.size
    }

    private fun relayOne(
        claimed: ClaimedCouponCommand,
        token: String,
    ) {
        val command = claimed.command
        if (command == null) {
            closeUnreadable(claimed, token)
            return
        }
        try {
            couponCommandPublishPort.publish(
                commandId = claimed.id,
                orderId = claimed.orderId,
                usageId = claimed.usageId,
                command = command,
            )
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw exception
        } catch (exception: Exception) {
            log.warn("outbox {} publish failed, retry later", claimed.id, exception)
            record(claimed) { retry(claimed, token, "publish ${exception.javaClass.simpleName}") }
            return
        }
        record(claimed) { awaitResult(claimed, token) }
    }

    private fun record(
        claimed: ClaimedCouponCommand,
        block: () -> Unit,
    ) {
        try {
            transactionTemplate.execute { block() }
        } catch (exception: Exception) {
            log.warn("outbox {} record failed, lease will expire and it will be resent", claimed.id, exception)
        }
    }

    private fun awaitResult(
        claimed: ClaimedCouponCommand,
        token: String,
    ) {
        alertAfterManyAttempts(claimed, "awaiting final result")
        val waitSeconds = backoffSeconds(claimed.attempts).coerceAtLeast(LEASE.seconds)
        couponOutboxRepository.awaitResult(
            id = claimed.id,
            token = token,
            resultDeadline = clock.instant().plusSeconds(waitSeconds),
        )
    }

    private fun retry(
        claimed: ClaimedCouponCommand,
        token: String,
        why: String,
    ) {
        alertAfterManyAttempts(claimed, why)
        couponOutboxRepository.retry(
            id = claimed.id,
            token = token,
            nextAttemptAt = clock.instant().plusSeconds(backoffSeconds(claimed.attempts)),
            why = why.take(WHY_MAX_LENGTH),
        )
    }

    private fun closeUnreadable(
        claimed: ClaimedCouponCommand,
        token: String,
    ) {
        log.error(
            "ALERT outbox {} unreadable order={} usage={}: {}",
            claimed.id,
            claimed.orderId,
            claimed.usageId,
            claimed.unreadable,
        )
        try {
            transactionTemplate.execute {
                couponOutboxRepository.fail(
                    id = claimed.id,
                    token = token,
                    result = "UNREADABLE ${claimed.unreadable}",
                )
            }
        } catch (exception: Exception) {
            log.warn("outbox {} unreadable close failed, lease will expire", claimed.id, exception)
        }
    }

    private fun alertAfterManyAttempts(
        claimed: ClaimedCouponCommand,
        why: String,
    ) {
        if (claimed.attempts + 1 < ALERT_AFTER) {
            return
        }
        log.error(
            "ALERT outbox {} {} order={} usage={} unresolved after {} attempts: {}",
            claimed.id,
            claimed.command?.type,
            claimed.orderId,
            claimed.usageId,
            claimed.attempts + 1,
            why,
        )
    }

    companion object {
        const val BATCH_SIZE = 20
        const val ALERT_AFTER = 10
        const val WHY_MAX_LENGTH = 200
    }
}
