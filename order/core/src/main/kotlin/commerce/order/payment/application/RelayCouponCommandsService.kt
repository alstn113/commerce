package commerce.order.payment.application

import commerce.order.order.application.OrderEventRecorder
import commerce.order.order.application.port.OrderRepository
import commerce.order.outbox.application.LEASE
import commerce.order.outbox.application.dto.ClaimedCouponCommand
import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.application.port.CouponPort
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.backoffSeconds
import commerce.order.outbox.domain.event.OrderEvent
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.domain.AttemptStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID

@Service
class RelayCouponCommandsService(
    private val couponOutboxRepository: CouponOutboxRepository,
    private val couponPort: CouponPort,
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val orderEventRecorder: OrderEventRecorder,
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
        val reply = send(claimed, command)
        try {
            transactionTemplate.execute {
                record(
                    claimed = claimed,
                    command = command,
                    token = token,
                    reply = reply,
                )
            }
        } catch (exception: Exception) {
            log.warn("outbox {} record failed, lease will expire and it will be resent", claimed.id, exception)
        }
    }

    private fun send(
        claimed: ClaimedCouponCommand,
        command: CouponCommand,
    ): CouponReply {
        return try {
            couponPort.send(
                usageId = claimed.usageId,
                command = command,
            )
        } catch (exception: Exception) {
            log.warn("outbox {} unexpected error, retry later", claimed.id, exception)
            CouponReply.RetryLater("error ${exception.javaClass.simpleName}")
        }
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
                couponOutboxRepository.finish(
                    id = claimed.id,
                    token = token,
                    done = false,
                    result = "UNREADABLE ${claimed.unreadable}",
                )
            }
        } catch (exception: Exception) {
            log.warn("outbox {} unreadable close failed, lease will expire", claimed.id, exception)
        }
    }

    private fun record(
        claimed: ClaimedCouponCommand,
        command: CouponCommand,
        token: String,
        reply: CouponReply,
    ) {
        val now = clock.instant()
        when (reply) {
            is CouponReply.Done -> recordDone(
                claimed = claimed,
                command = command,
                token = token,
                reply = reply,
                now = now,
            )

            is CouponReply.RetryLater -> retry(
                claimed = claimed,
                token = token,
                why = reply.why,
                now = now,
            )

            is CouponReply.NotSent -> couponOutboxRepository.postpone(
                id = claimed.id,
                token = token,
                nextAttemptAt = now.plusSeconds(backoffSeconds(claimed.attempts)),
                why = reply.why,
            )

            is CouponReply.Rejected -> recordRejected(
                claimed = claimed,
                command = command,
                token = token,
                reply = reply,
                now = now,
            )
        }
    }

    private fun recordDone(
        claimed: ClaimedCouponCommand,
        command: CouponCommand,
        token: String,
        reply: CouponReply.Done,
        now: Instant,
    ) {
        val finished = couponOutboxRepository.finish(
            id = claimed.id,
            token = token,
            done = true,
            result = "OK ${reply.result ?: ""}",
        )
        if (!finished) {
            return
        }
        when (command) {
            is CouponCommand.Release -> paymentAttemptRepository.moveByUsage(
                usageId = claimed.usageId,
                from = AttemptStatus.RELEASING,
                to = AttemptStatus.CLOSED,
                now = now,
            )

            is CouponCommand.Restore -> recordRestored(claimed, reply)

            is CouponCommand.Confirm -> Unit
        }
    }

    private fun recordRestored(
        claimed: ClaimedCouponCommand,
        reply: CouponReply.Done,
    ) {
        orderRepository.updateCouponResult(
            orderId = claimed.orderId,
            result = reply.result,
        )
        if (reply.result != COMPENSATED) {
            return
        }
        val couponId = reply.compensationCouponId
        val expiresAt = reply.expiresAt
        if (couponId == null || expiresAt == null) {
            log.error(
                "ALERT outbox {} order={} compensated without coupon id or expiry, no notification",
                claimed.id,
                claimed.orderId,
            )
            return
        }
        orderEventRecorder.record(
            orderId = claimed.orderId,
            userId = orderRepository.findUserId(claimed.orderId),
            event = OrderEvent.CouponCompensated(
                couponId = couponId,
                expiresAt = expiresAt,
            ),
        )
    }

    private fun recordRejected(
        claimed: ClaimedCouponCommand,
        command: CouponCommand,
        token: String,
        reply: CouponReply.Rejected,
        now: Instant,
    ) {
        val finished = couponOutboxRepository.finish(
            id = claimed.id,
            token = token,
            done = false,
            result = "${reply.reason} ${reply.detail}",
        )
        if (!finished) {
            return
        }
        if (command is CouponCommand.Confirm && reply.kind == RejectKind.UNPROCESSABLE) {
            orderRepository.hold(claimed.orderId)
        } else if (command is CouponCommand.Release) {
            paymentAttemptRepository.moveByUsage(
                usageId = claimed.usageId,
                from = AttemptStatus.RELEASING,
                to = AttemptStatus.MANUAL_REVIEW,
                now = now,
            )
        }
        log.error(
            "ALERT outbox {} rejected order={} usage={} {} {}",
            command.name,
            claimed.orderId,
            claimed.usageId,
            reply.reason,
            reply.detail,
        )
    }

    private fun retry(
        claimed: ClaimedCouponCommand,
        token: String,
        why: String,
        now: Instant,
    ) {
        if (claimed.attempts + 1 >= ALERT_AFTER) {
            log.error(
                "ALERT outbox {} {} order={} usage={} retried {} times: {}",
                claimed.id,
                claimed.command?.name,
                claimed.orderId,
                claimed.usageId,
                claimed.attempts + 1,
                why,
            )
        }
        couponOutboxRepository.retry(
            id = claimed.id,
            token = token,
            nextAttemptAt = now.plusSeconds(backoffSeconds(claimed.attempts)),
            why = why.take(WHY_MAX_LENGTH),
        )
    }

    companion object {
        const val BATCH_SIZE = 20
        const val ALERT_AFTER = 10
        const val WHY_MAX_LENGTH = 200
        const val COMPENSATED = "COMPENSATED"
    }
}
