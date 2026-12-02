package com.commerce.order.payment.infra.tosspayments

import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.exception.PgUnavailableException
import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.payment.domain.PgSettlement
import com.commerce.order.payment.domain.PgTransaction
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Instant
import java.time.LocalDate

@Component
class TossPaymentsAdapter(
    private val tossPaymentsClient: TossPaymentsClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
) : PaymentGateway {
    private val log = LoggerFactory.getLogger(javaClass)
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)

    override fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome {
        return try {
            val payment = guarded {
                tossPaymentsClient.confirm(
                    paymentKey = paymentKey,
                    orderId = attemptId,
                    amount = amount,
                    idempotencyKey = attemptId,
                )
            }
            ofStatus(payment.status) ?: PaymentOutcome.UNKNOWN
        } catch (exception: TossPaymentsApiException) {
            outcomeOfFailure(attemptId, exception)
        } catch (ignored: PgTimeoutException) {
            PaymentOutcome.UNKNOWN
        }
    }

    private fun outcomeOfFailure(attemptId: String, exception: TossPaymentsApiException): PaymentOutcome {
        if (exception.code in FINAL_FAILURE) {
            return PaymentOutcome.DECLINED
        }
        log.warn(
            "tosspayments confirm attempt={} status={} code={} → treat as unknown",
            attemptId,
            exception.httpStatus,
            exception.code,
        )
        return PaymentOutcome.UNKNOWN
    }

    override fun outcomeOf(paymentKey: String, attemptId: String): PaymentOutcome? {
        val payment = tossPaymentsClient.getByPaymentKey(paymentKey) ?: return null
        if (payment.orderId != attemptId) {
            log.warn(
                "tosspayments lookup paymentKey={} belongs to order={}, expected {}",
                paymentKey,
                payment.orderId,
                attemptId,
            )
            return null
        }
        return ofStatus(payment.status)
    }

    override fun cancel(
        paymentKey: String,
        reason: String,
        amount: Long,
        idempotencyKey: String,
    ) {
        try {
            guarded {
                tossPaymentsClient.cancel(
                    paymentKey = paymentKey,
                    cancelReason = reason,
                    cancelAmount = amount,
                    idempotencyKey = idempotencyKey,
                )
            }
        } catch (exception: TossPaymentsApiException) {
            if (exception.code != ALREADY_CANCELED_PAYMENT) {
                throw exception
            }
        }
    }

    private fun <T> guarded(call: () -> T): T {
        try {
            return circuitBreaker.executeSupplier { call() }
        } catch (exception: CallNotPermittedException) {
            throw PgUnavailableException(exception)
        }
    }

    override fun snapshot(attemptId: String): PgPayment? {
        return tossPaymentsClient.getByOrderId(attemptId)?.let { payment ->
            PgPayment(
                paymentKey = payment.paymentKey,
                outcome = ofStatus(payment.status),
                totalAmount = payment.totalAmount,
                canceledAmount = payment.totalAmount - payment.balanceAmount,
            )
        }
    }

    override fun transactions(from: Instant, to: Instant): List<PgTransaction> {
        return tossPaymentsClient
            .transactions(
                from = from,
                to = to,
            ).map { transaction ->
                val kind = if (transaction.status == DONE) {
                    PgTransaction.Kind.APPROVE
                } else {
                    PgTransaction.Kind.CANCEL
                }
                PgTransaction(
                    attemptId = transaction.orderId,
                    kind = kind,
                    amount = transaction.amount,
                    transactedAt = transaction.transactionAt,
                )
            }
    }

    override fun settlements(soldDate: LocalDate): List<PgSettlement> {
        return tossPaymentsClient.settlements(soldDate).map { settlement ->
            PgSettlement(
                attemptId = settlement.orderId,
                amount = settlement.amount,
                fees = settlement.fees,
                payOut = settlement.payOutAmount,
            )
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "tosspayments"
        const val DONE = "DONE"
        const val ALREADY_CANCELED_PAYMENT = "ALREADY_CANCELED_PAYMENT"
        val FINAL_FAILURE = setOf(
            "REJECT_CARD_PAYMENT",
            "REJECT_CARD_COMPANY",
            "INVALID_REJECT_CARD",
            "NOT_FOUND_PAYMENT_SESSION",
        )

        fun ofStatus(status: String?): PaymentOutcome? {
            return when (status) {
                "DONE", "CANCELED", "PARTIAL_CANCELED" -> PaymentOutcome.APPROVED
                "ABORTED", "EXPIRED" -> PaymentOutcome.DECLINED
                else -> null
            }
        }
    }
}
