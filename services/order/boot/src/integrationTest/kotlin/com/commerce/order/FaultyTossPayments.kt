package com.commerce.order

import com.commerce.order.payment.infra.tosspayments.FakeTossPayments
import com.commerce.order.payment.infra.tosspayments.PgTimeoutException
import com.commerce.order.payment.infra.tosspayments.TossPaymentsApiException
import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import com.commerce.order.payment.infra.tosspayments.dto.SettlementResponse
import com.commerce.order.payment.infra.tosspayments.dto.TransactionResponse
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

class FaultyTossPayments(clock: Clock) : FakeTossPayments(clock) {
    enum class Fault {
        DECLINE,
        TIMEOUT_BEFORE,
        TIMEOUT_AFTER_APPROVE,
        PROCESSING,
        PROVIDER_ERROR,
        CARD_COMPANY_TIMEOUT,
        CARD_COMPANY_REJECT,
    }

    private val faults = ConcurrentLinkedQueue<Fault>()
    val lookups = AtomicInteger()
    val cancelCalls = AtomicInteger()

    @Volatile var afterConfirm: (() -> Unit)? = null

    @Volatile var beforeLookupByOrderId: (() -> Unit)? = null

    @Volatile var loseNextCancelResponse = false

    @Volatile var down = false

    @Volatile var lookupDown = false

    @Volatile var delayedSettlementAttemptId: String? = null

    fun inject(vararg injected: Fault): Boolean {
        return faults.addAll(injected)
    }

    fun pendingFaults(): Int {
        return faults.size
    }

    fun reset() {
        clear()
        faults.clear()
        lookups.set(0)
        cancelCalls.set(0)
        afterConfirm = null
        beforeLookupByOrderId = null
        loseNextCancelResponse = false
        down = false
        lookupDown = false
        delayedSettlementAttemptId = null
    }

    override fun confirm(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse {
        val response = super.confirm(paymentKey, orderId, amount, idempotencyKey)
        afterConfirm?.invoke()
        return response
    }

    @Synchronized
    override fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse {
        cancelCalls.incrementAndGet()
        val response = super.cancel(paymentKey, cancelReason, cancelAmount, idempotencyKey)
        if (loseNextCancelResponse) {
            loseNextCancelResponse = false
            throw PgTimeoutException()
        }
        return response
    }

    @Synchronized
    fun resolveCardCompany(orderId: String, approved: Boolean) {
        val payment = checkNotNull(paymentsByOrderId[orderId])
        check(payment.cardPending)
        payment.cardPending = false
        if (approved) {
            payment.status = DONE
            recordTransaction(
                payment = payment,
                status = DONE,
                amount = payment.amount,
            )
        } else {
            payment.status = ABORTED
        }
    }

    @Synchronized
    fun forceApprove(orderId: String) {
        val payment = checkNotNull(paymentsByOrderId[orderId])
        payment.status = DONE
        recordTransaction(
            payment = payment,
            status = DONE,
            amount = payment.amount,
        )
    }

    override fun checkAvailable() {
        if (down) {
            throw PgTimeoutException()
        }
    }

    override fun confirmFirst(
        paymentKey: String,
        orderId: String,
        amount: Long,
        responseKey: String,
    ): PaymentLookupResponse {
        when (faults.poll()) {
            Fault.TIMEOUT_BEFORE -> throw PgTimeoutException()

            Fault.PROCESSING -> throw TossPaymentsApiException(409, "IDEMPOTENT_REQUEST_PROCESSING")

            Fault.PROVIDER_ERROR -> throw TossPaymentsApiException(400, "PROVIDER_ERROR")

            Fault.DECLINE -> return remember(responseKey) {
                paymentsByOrderId[orderId]?.status = ABORTED
                throw TossPaymentsApiException(403, "REJECT_CARD_PAYMENT")
            }

            Fault.TIMEOUT_AFTER_APPROVE -> {
                remember(responseKey) {
                    approve(
                        paymentKey = paymentKey,
                        orderId = orderId,
                        amount = amount,
                    )
                }
                throw PgTimeoutException()
            }

            Fault.CARD_COMPANY_TIMEOUT -> return remember(responseKey) {
                paymentsByOrderId[orderId]?.cardPending = true
                throw TossPaymentsApiException(500, "FAILED_CARD_COMPANY_RESPONSE")
            }

            Fault.CARD_COMPANY_REJECT -> return remember(responseKey) {
                paymentsByOrderId[orderId]?.status = ABORTED
                throw TossPaymentsApiException(403, "REJECT_CARD_COMPANY")
            }

            null -> return super.confirmFirst(
                paymentKey = paymentKey,
                orderId = orderId,
                amount = amount,
                responseKey = responseKey,
            )
        }
    }

    override fun getByOrderId(orderId: String): PaymentLookupResponse? {
        beforeLookupByOrderId?.invoke()
        lookups.incrementAndGet()
        if (down || lookupDown) {
            throw PgTimeoutException()
        }
        return super.getByOrderId(orderId)
    }

    override fun getByPaymentKey(paymentKey: String): PaymentLookupResponse? {
        lookups.incrementAndGet()
        if (down || lookupDown) {
            throw PgTimeoutException()
        }
        return super.getByPaymentKey(paymentKey)
    }

    override fun settlements(soldDate: LocalDate): List<SettlementResponse> {
        return super.settlements(soldDate).filterNot { settlement -> settlement.orderId == delayedSettlementAttemptId }
    }

    override fun transactions(from: Instant, to: Instant): List<TransactionResponse> {
        if (down) {
            throw PgTimeoutException()
        }
        return super.transactions(from, to)
    }
}
