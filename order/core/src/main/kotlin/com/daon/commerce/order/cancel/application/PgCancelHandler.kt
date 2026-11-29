package com.daon.commerce.order.cancel.application

import com.daon.commerce.order.cancel.application.dto.PgCancelRequest
import com.daon.commerce.order.cancel.application.exception.CancelNeedsReviewException
import com.daon.commerce.order.cancel.application.port.PgCancelRequestRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

@Component
class PgCancelHandler(
    private val pgCancelRequestRepository: PgCancelRequestRepository,
    private val paymentGatewayPort: PaymentGatewayPort,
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

    fun send(request: PgCancelRequest) {
        if (request.requestedAt.isBefore(clock.instant().minus(SAFE_RETRY))) {
            log.error(
                "ALERT cancel {} first sent at {}: idempotency key may have expired, not resending (check PG cancels)",
                request.key,
                request.requestedAt,
            )
            throw CancelNeedsReviewException()
        }
        paymentGatewayPort.cancel(
            paymentKey = request.paymentKey,
            reason = request.reason,
            amount = request.amount,
            idempotencyKey = request.key,
        )
        pgCancelRequestRepository.markDone(
            key = request.key,
            now = clock.instant(),
        )
    }

    fun discardUnsent(keys: Collection<String>) {
        pgCancelRequestRepository.discardUnsent(keys)
    }

    companion object {
        val SAFE_RETRY: Duration = Duration.ofDays(14)
    }
}
