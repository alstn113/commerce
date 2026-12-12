package com.commerce.order.payment.infra.tosspayments

import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.exception.PgUnavailableException
import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.payment.domain.PgSettlement
import com.commerce.order.payment.domain.PgTransaction
import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreaker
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
    private val lookupBreaker = circuitBreakerRegistry.circuitBreaker("tosspayments-lookup")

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
            payment.outcomeFor(paymentKey = paymentKey, attemptId = attemptId, amount = amount)
                ?: PaymentOutcome.UNKNOWN
        } catch (exception: TossPaymentsApiException) {
            if (exception.code == "ALREADY_PROCESSED_PAYMENT" && exception.httpStatus in setOf(400, 409)) {
                return confirmedApproval(paymentKey, attemptId, amount)
            }
            outcomeOfFailure(attemptId, exception)
        } catch (ignored: PgTimeoutException) {
            PaymentOutcome.UNKNOWN
        }
    }

    private fun confirmedApproval(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome {
        // 이미 보낸 승인의 후속 조회가 서킷에 막혀도 미전송으로 되돌릴 수 없습니다.
        return try {
            outcomeOf(paymentKey, attemptId, amount)?.takeIf { it == PaymentOutcome.APPROVED } ?: PaymentOutcome.UNKNOWN
        } catch (exception: RuntimeException) {
            log.warn("승인 재조회에 실패했습니다. attempt={} cause={}", attemptId, exception.javaClass.simpleName)
            PaymentOutcome.UNKNOWN
        }
    }

    private fun outcomeOfFailure(attemptId: String, exception: TossPaymentsApiException): PaymentOutcome {
        if (FINAL_FAILURE[exception.code] == exception.httpStatus) {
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

    override fun outcomeOf(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome? {
        val payment = guarded(lookupBreaker) { tossPaymentsClient.getByPaymentKey(paymentKey) } ?: return null
        return payment.outcomeFor(paymentKey = paymentKey, attemptId = attemptId, amount = amount)
    }

    private fun PaymentLookupResponse.outcomeFor(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome? {
        if (orderId != attemptId || this.paymentKey != paymentKey || totalAmount != amount) {
            return PaymentOutcome.UNKNOWN
        }
        return toPgPayment().outcomeFor(amount)
    }

    override fun cancel(
        attemptId: String,
        paymentKey: String,
        reason: String,
        amount: Long,
        idempotencyKey: String,
    ): Boolean {
        val payment = try {
            guarded {
                tossPaymentsClient.cancel(
                    paymentKey = paymentKey,
                    cancelReason = reason,
                    cancelAmount = amount,
                    idempotencyKey = idempotencyKey,
                )
            }
        } catch (exception: TossPaymentsApiException) {
            if (exception.code == ALREADY_CANCELED_PAYMENT) {
                return false
            }
            throw exception
        }
        if (payment.paymentKey != paymentKey || payment.orderId != attemptId) {
            return false
        }
        val latest = payment.cancels.orEmpty().singleOrNull { it.transactionKey == payment.lastTransactionKey }
            ?: return false
        val canceled = payment.totalAmount - payment.balanceAmount
        val expectedStatus = if (payment.balanceAmount == 0L) "CANCELED" else "PARTIAL_CANCELED"
        return payment.status == expectedStatus &&
            payment.balanceAmount >= 0 &&
            canceled >= amount &&
            latest.transactionKey.isNotBlank() &&
            latest.cancelStatus == DONE &&
            latest.cancelAmount == amount &&
            latest.cancelReason == reason &&
            latest.refundableAmount == payment.balanceAmount
    }

    private fun <T> guarded(breaker: CircuitBreaker = circuitBreaker, call: () -> T): T {
        try {
            return breaker.executeSupplier { call() }
        } catch (exception: CallNotPermittedException) {
            throw PgUnavailableException(exception)
        }
    }

    override fun snapshot(attemptId: String): PgPayment? {
        val payment = guarded(lookupBreaker) { tossPaymentsClient.getByOrderId(attemptId) } ?: return null
        check(payment.orderId == attemptId) { "PG 거래 조회 응답의 주문 ID가 결제 시도 ID와 다릅니다." }
        return payment.toPgPayment()
    }

    private fun PaymentLookupResponse.toPgPayment(): PgPayment {
        return PgPayment(
            paymentKey = paymentKey,
            status = when (status) {
                "DONE" -> PgPayment.Status.APPROVED

                "CANCELED" -> if (balanceAmount == 0L) PgPayment.Status.CANCELED else PgPayment.Status.UNKNOWN

                "PARTIAL_CANCELED" -> {
                    if (balanceAmount in 1 until totalAmount) PgPayment.Status.CANCELED else PgPayment.Status.UNKNOWN
                }

                "ABORTED", "EXPIRED" -> PgPayment.Status.DECLINED

                "READY", "IN_PROGRESS" -> PgPayment.Status.PENDING

                else -> PgPayment.Status.UNKNOWN
            },
            totalAmount = totalAmount,
            canceledAmount = totalAmount - balanceAmount,
        )
    }

    override fun transactions(from: Instant, to: Instant): List<PgTransaction> {
        return tossPaymentsClient
            .transactions(
                from = from,
                to = to,
            ).map { transaction ->
                val kind = when (transaction.status) {
                    DONE -> PgTransaction.Kind.APPROVE
                    "CANCELED", "PARTIAL_CANCELED" -> PgTransaction.Kind.CANCEL
                    else -> PgTransaction.Kind.OTHER
                }
                PgTransaction(
                    attemptId = transaction.orderId,
                    kind = kind,
                    amount = transaction.amount,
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
        private val FINAL_FAILURE = mapOf(
            "REJECT_CARD_PAYMENT" to 403,
            "REJECT_CARD_COMPANY" to 403,
            "INVALID_REJECT_CARD" to 400,
            "NOT_FOUND_PAYMENT_SESSION" to 404,
        )
    }
}
