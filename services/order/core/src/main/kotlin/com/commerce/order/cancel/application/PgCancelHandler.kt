package com.commerce.order.cancel.application

import com.commerce.order.cancel.application.dto.PgCancelRequest
import com.commerce.order.cancel.application.exception.CancelNeedsReviewException
import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.domain.PgPayment
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

@Component
class PgCancelHandler(
    private val pgCancelRequestRepository: PgCancelRequestRepository,
    private val paymentGateway: PaymentGateway,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun record(
        key: String,
        attemptId: String,
        paymentKey: String,
        amount: Long,
        reason: String,
    ): PgCancelRequest {
        return pgCancelRequestRepository.record(
            PgCancelRequest(
                key = key,
                attemptId = attemptId,
                paymentKey = paymentKey,
                amount = amount,
                reason = reason,
                requestedAt = clock.instant(),
            ),
        )
    }

    fun send(request: PgCancelRequest, heldOrderApprovedAmount: Long? = null) {
        if (request.requestedAt.isBefore(clock.instant().minus(SAFE_RETRY))) {
            log.error(
                "ALERT cancel {} first sent at {}: idempotency key may have expired, not resending (check PG cancels)",
                request.key,
                request.requestedAt,
            )
            throw CancelNeedsReviewException()
        }
        val confirmed = paymentGateway.cancel(
            attemptId = request.attemptId,
            paymentKey = request.paymentKey,
            reason = request.reason,
            amount = request.amount,
            idempotencyKey = request.key,
        )
        if (!confirmed && !fullyRefundedHeldOrder(request, heldOrderApprovedAmount)) {
            throw CancelNeedsReviewException()
        }
        pgCancelRequestRepository.markDone(
            key = request.key,
            now = clock.instant(),
        )
    }

    private fun fullyRefundedHeldOrder(request: PgCancelRequest, approvedAmount: Long?): Boolean {
        if (approvedAmount == null || approvedAmount < request.amount) {
            return false
        }
        val payment = paymentGateway.snapshot(request.attemptId) ?: return false
        return payment.paymentKey == request.paymentKey &&
            payment.status == PgPayment.Status.CANCELED &&
            payment.totalAmount == approvedAmount &&
            payment.canceledAmount == approvedAmount
    }

    fun discardUnsent(keys: Collection<String>) {
        pgCancelRequestRepository.discardUnsent(keys)
    }

    companion object {
        const val NET_CANCEL_REASON = "주문 종료 뒤 확인된 승인 취소(망취소)"
        val SAFE_RETRY: Duration = Duration.ofDays(14)
    }
}
