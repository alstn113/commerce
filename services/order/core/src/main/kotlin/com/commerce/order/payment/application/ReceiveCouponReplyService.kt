package com.commerce.order.payment.application

import com.commerce.order.ordering.application.OrderEventRecorder
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.domain.CouponCommandReference
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.outbox.domain.CouponReply
import com.commerce.order.outbox.domain.RejectKind
import com.commerce.order.outbox.domain.RestoreResult
import com.commerce.order.outbox.domain.backoffSeconds
import com.commerce.order.outbox.domain.event.OrderEvent
import com.commerce.order.payment.application.dto.ReceiveCouponReplyCommand
import com.commerce.order.payment.domain.AttemptStatus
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
            is CouponReply.Done -> recordDone(command.reference, reply)
            is CouponReply.RetryLater -> postpone(command.reference, reply)
            is CouponReply.Rejected -> recordRejected(command.reference, reply)
        }
    }

    private fun recordDone(reference: CouponCommandReference, reply: CouponReply.Done) {
        val finished = couponOutboxRepository.finish(
            reference = reference,
            done = true,
            result = "OK ${reply.result ?: ""}",
        )
        if (!finished) {
            logIgnored(reference)
            return
        }
        when (reference.type) {
            CouponCommandType.RELEASE -> paymentAttemptRepository.moveByUsage(
                usageId = reference.usageId,
                from = AttemptStatus.RELEASING,
                to = AttemptStatus.CLOSED,
                now = clock.instant(),
            )

            CouponCommandType.RESTORE -> recordRestored(reference, reply)

            CouponCommandType.CONFIRM -> Unit
        }
    }

    private fun recordRestored(reference: CouponCommandReference, reply: CouponReply.Done) {
        orderRepository.updateCouponResult(
            orderId = reference.orderId,
            result = reply.result,
        )
        if (reply.result != RestoreResult.COMPENSATED.name) {
            return
        }
        orderEventRecorder.record(
            orderId = reference.orderId,
            userId = orderRepository.findUserId(reference.orderId),
            event = OrderEvent.CouponCompensated(
                couponId = checkNotNull(reply.compensationCouponId),
                expiresAt = checkNotNull(reply.expiresAt),
            ),
        )
    }

    private fun recordRejected(reference: CouponCommandReference, reply: CouponReply.Rejected) {
        val finished = couponOutboxRepository.finish(
            reference = reference,
            done = false,
            result = "${reply.reason} ${reply.detail}",
        )
        if (!finished) {
            logIgnored(reference)
            return
        }
        if (reference.type == CouponCommandType.CONFIRM && reply.kind == RejectKind.UNPROCESSABLE) {
            orderRepository.hold(reference.orderId)
        } else if (reference.type == CouponCommandType.RELEASE) {
            paymentAttemptRepository.moveByUsage(
                usageId = reference.usageId,
                from = AttemptStatus.RELEASING,
                to = AttemptStatus.MANUAL_REVIEW,
                now = clock.instant(),
            )
        }
        log.error(
            "ALERT outbox {} {} rejected order={} usage={} {} {}",
            reference.commandId,
            reference.type,
            reference.orderId,
            reference.usageId,
            reply.reason,
            reply.detail,
        )
    }

    private fun postpone(reference: CouponCommandReference, reply: CouponReply.RetryLater) {
        val attempts = couponOutboxRepository.attemptsOf(reference.commandId) ?: 0
        val postponed = couponOutboxRepository.postpone(
            reference = reference,
            nextAttemptAt = clock.instant().plusSeconds(backoffSeconds(attempts)),
            why = reply.why,
        )
        if (!postponed) {
            logIgnored(reference)
        }
    }

    private fun logIgnored(reference: CouponCommandReference) {
        log.info(
            "outbox {} {} order={} usage={} has no open row for this result, ignored",
            reference.commandId,
            reference.type,
            reference.orderId,
            reference.usageId,
        )
    }
}
