package com.daon.commerce.order.payment.application

import com.daon.commerce.order.ordering.application.OrderEventRecorder
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.outbox.domain.CouponReply
import com.daon.commerce.order.outbox.domain.RejectKind
import com.daon.commerce.order.outbox.domain.RestoreResult
import com.daon.commerce.order.outbox.domain.backoffSeconds
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.payment.application.dto.ReceiveCouponReplyCommand
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class ReceiveCouponReplyService(
    private val couponOutboxRepository: CouponOutboxRepository,
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val orderEventRecorder: OrderEventRecorder,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    operator fun invoke(command: ReceiveCouponReplyCommand) {
        when (val reply = command.reply) {
            is CouponReply.Done -> recordDone(command, reply)
            is CouponReply.RetryLater -> postpone(command, reply)
            is CouponReply.Rejected -> recordRejected(command, reply)
        }
    }

    private fun recordDone(
        command: ReceiveCouponReplyCommand,
        reply: CouponReply.Done,
    ) {
        val finished = couponOutboxRepository.finish(
            id = command.commandId,
            orderId = command.orderId,
            usageId = command.usageId,
            type = command.type,
            done = true,
            result = "OK ${reply.result ?: ""}",
        )
        if (!finished) {
            logIgnored(command)
            return
        }
        when (command.type) {
            CouponCommandType.RELEASE -> paymentAttemptRepository.moveByUsage(
                usageId = command.usageId,
                from = AttemptStatus.RELEASING,
                to = AttemptStatus.CLOSED,
                now = clock.instant(),
            )

            CouponCommandType.RESTORE -> recordRestored(command, reply)

            CouponCommandType.CONFIRM -> Unit
        }
    }

    private fun recordRestored(
        command: ReceiveCouponReplyCommand,
        reply: CouponReply.Done,
    ) {
        orderRepository.updateCouponResult(
            orderId = command.orderId,
            result = reply.result,
        )
        if (reply.result != RestoreResult.COMPENSATED.name) {
            return
        }
        val couponId = reply.compensationCouponId
        val expiresAt = reply.expiresAt
        if (couponId == null || expiresAt == null) {
            log.error(
                "ALERT outbox {} order={} compensated without coupon id or expiry, no notification",
                command.commandId,
                command.orderId,
            )
            return
        }
        orderEventRecorder.record(
            orderId = command.orderId,
            userId = orderRepository.findUserId(command.orderId),
            event = OrderEvent.CouponCompensated(
                couponId = couponId,
                expiresAt = expiresAt,
            ),
        )
    }

    private fun recordRejected(
        command: ReceiveCouponReplyCommand,
        reply: CouponReply.Rejected,
    ) {
        val finished = couponOutboxRepository.finish(
            id = command.commandId,
            orderId = command.orderId,
            usageId = command.usageId,
            type = command.type,
            done = false,
            result = "${reply.reason} ${reply.detail}",
        )
        if (!finished) {
            logIgnored(command)
            return
        }
        if (command.type == CouponCommandType.CONFIRM && reply.kind == RejectKind.UNPROCESSABLE) {
            orderRepository.hold(command.orderId)
        } else if (command.type == CouponCommandType.RELEASE) {
            paymentAttemptRepository.moveByUsage(
                usageId = command.usageId,
                from = AttemptStatus.RELEASING,
                to = AttemptStatus.MANUAL_REVIEW,
                now = clock.instant(),
            )
        }
        log.error(
            "ALERT outbox {} {} rejected order={} usage={} {} {}",
            command.commandId,
            command.type,
            command.orderId,
            command.usageId,
            reply.reason,
            reply.detail,
        )
    }

    private fun postpone(
        command: ReceiveCouponReplyCommand,
        reply: CouponReply.RetryLater,
    ) {
        val attempts = couponOutboxRepository.attemptsOf(command.commandId) ?: 0
        val postponed = couponOutboxRepository.postpone(
            id = command.commandId,
            orderId = command.orderId,
            usageId = command.usageId,
            type = command.type,
            nextAttemptAt = clock.instant().plusSeconds(backoffSeconds(attempts)),
            why = reply.why,
        )
        if (!postponed) {
            logIgnored(command)
        }
    }

    private fun logIgnored(command: ReceiveCouponReplyCommand) {
        log.info(
            "outbox {} {} order={} usage={} has no open row for this result, ignored",
            command.commandId,
            command.type,
            command.orderId,
            command.usageId,
        )
    }
}
