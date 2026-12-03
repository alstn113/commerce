package com.commerce.order.payment.infra.tosspayments

import com.commerce.order.payment.application.DevPaymentGatewayControl
import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import com.commerce.order.payment.infra.tosspayments.dto.SettlementResponse
import com.commerce.order.payment.infra.tosspayments.dto.TransactionResponse
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

open class FakeTossPayments(private val clock: Clock) :
    TossPaymentsClient,
    DevPaymentGatewayControl {
    protected class Payment(
        val paymentKey: String,
        val orderId: String,
        val amount: Long,
        val authenticatedAt: Instant,
    ) {
        var status = IN_PROGRESS
        val cancels = mutableListOf<PaymentLookupResponse.Cancel>()
        var canceled = 0L
        var cardPending = false

        fun toResponse(): PaymentLookupResponse {
            return PaymentLookupResponse(
                paymentKey = paymentKey,
                orderId = orderId,
                status = status,
                totalAmount = amount,
                balanceAmount = amount - canceled,
                lastTransactionKey = cancels.lastOrNull()?.transactionKey,
                cancels = cancels.toList(),
            )
        }
    }

    private val recordedTransactions = CopyOnWriteArrayList<TransactionResponse>()
    protected val paymentsByOrderId = ConcurrentHashMap<String, Payment>()
    private val firstResponses = ConcurrentHashMap<String, Result<PaymentLookupResponse>>()
    private val devFaults = ConcurrentLinkedQueue<DevFault>()
    val confirmCalls = AtomicInteger()

    // 왜: 컨트롤러 시험이 /dev를 통해 건 장애와 통합 시험이 직접 주입한 장애를 구분합니다.
    enum class DevFault {
        DECLINE,
        TIMEOUT_AFTER_APPROVE,
    }

    override fun authenticate(orderId: String, amount: Long): String {
        val paymentKey = "tpk_" + UUID.randomUUID().toString().replace("-", "")
        paymentsByOrderId[orderId] = Payment(
            paymentKey = paymentKey,
            orderId = orderId,
            amount = amount,
            authenticatedAt = clock.instant(),
        )
        return paymentKey
    }

    override fun confirm(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse {
        synchronized(this) {
            confirmCalls.incrementAndGet()
            checkAvailable()
            val responseKey = "confirm|$idempotencyKey"
            val firstResponse = firstResponses[responseKey]
            if (firstResponse != null) {
                return firstResponse.getOrThrow()
            }
            return confirmFirst(
                paymentKey = paymentKey,
                orderId = orderId,
                amount = amount,
                responseKey = responseKey,
            )
        }
    }

    protected open fun checkAvailable() {
    }

    protected open fun confirmFirst(
        paymentKey: String,
        orderId: String,
        amount: Long,
        responseKey: String,
    ): PaymentLookupResponse {
        when (devFaults.poll()) {
            DevFault.DECLINE -> return remember(responseKey) {
                paymentsByOrderId[orderId]?.status = ABORTED
                throw TossPaymentsApiException(403, "REJECT_CARD_PAYMENT")
            }

            DevFault.TIMEOUT_AFTER_APPROVE -> {
                remember(responseKey) {
                    approve(
                        paymentKey = paymentKey,
                        orderId = orderId,
                        amount = amount,
                    )
                }
                throw PgTimeoutException()
            }

            null -> return remember(responseKey) {
                approve(
                    paymentKey = paymentKey,
                    orderId = orderId,
                    amount = amount,
                )
            }
        }
    }

    override fun injectDevFault(fault: String): Int {
        devFaults.add(DevFault.valueOf(fault))
        return devFaults.size
    }

    override fun pendingDevFaults(): Int {
        return devFaults.size
    }

    override fun canceledAmount(orderId: String): Long {
        return paymentsByOrderId[orderId]?.canceled ?: 0
    }

    override fun confirmCallCount(): Int {
        return confirmCalls.get()
    }

    protected fun approve(paymentKey: String, orderId: String, amount: Long): PaymentLookupResponse {
        val payment = paymentsByOrderId[orderId]?.takeIf { found -> found.paymentKey == paymentKey }
            ?: throw TossPaymentsApiException(404, "NOT_FOUND_PAYMENT_SESSION")
        expire(payment)
        if (payment.status == EXPIRED) {
            throw TossPaymentsApiException(404, "NOT_FOUND_PAYMENT_SESSION")
        }
        if (payment.status != IN_PROGRESS) {
            throw TossPaymentsApiException(400, "ALREADY_PROCESSED_PAYMENT")
        }
        if (payment.amount != amount) {
            throw TossPaymentsApiException(400, "INVALID_REQUEST")
        }
        payment.status = DONE
        recordTransaction(
            payment = payment,
            status = DONE,
            amount = amount,
        )
        return payment.toResponse()
    }

    override fun getByOrderId(orderId: String): PaymentLookupResponse? {
        val payment = paymentsByOrderId[orderId] ?: return null
        expire(payment)
        return payment.toResponse()
    }

    override fun getByPaymentKey(paymentKey: String): PaymentLookupResponse? {
        val payment = paymentsByOrderId.values.firstOrNull { found -> found.paymentKey == paymentKey } ?: return null
        expire(payment)
        return payment.toResponse()
    }

    @Synchronized
    override fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse {
        val responseKey = "cancel|$idempotencyKey"
        val firstResponse = firstResponses[responseKey]
        if (firstResponse != null) {
            return firstResponse.getOrThrow()
        }
        return remember(responseKey) {
            cancelPayment(
                paymentKey = paymentKey,
                cancelReason = cancelReason,
                cancelAmount = cancelAmount,
            )
        }
    }

    private fun cancelPayment(paymentKey: String, cancelReason: String, cancelAmount: Long): PaymentLookupResponse {
        require(cancelReason.isNotBlank())
        val payment = paymentsByOrderId.values.firstOrNull { found -> found.paymentKey == paymentKey }
            ?: throw TossPaymentsApiException(404, "NOT_FOUND_PAYMENT")
        if (payment.status == CANCELED) {
            throw TossPaymentsApiException(400, "ALREADY_CANCELED_PAYMENT")
        }
        if (payment.status !in setOf(DONE, PARTIAL_CANCELED)) {
            throw TossPaymentsApiException(400, "NOT_CANCELABLE_PAYMENT")
        }
        if (payment.canceled + cancelAmount > payment.amount) {
            throw TossPaymentsApiException(400, "NOT_CANCELABLE_AMOUNT")
        }
        payment.canceled += cancelAmount
        payment.status = if (payment.canceled == payment.amount) {
            CANCELED
        } else {
            PARTIAL_CANCELED
        }
        val transactionKey = recordTransaction(
            payment = payment,
            status = payment.status,
            amount = cancelAmount,
        )
        payment.cancels.add(
            PaymentLookupResponse.Cancel(
                transactionKey = transactionKey,
                cancelAmount = cancelAmount,
                cancelReason = cancelReason,
                cancelStatus = DONE,
                refundableAmount = payment.amount - payment.canceled,
            ),
        )
        return payment.toResponse()
    }

    override fun transactions(from: Instant, to: Instant): List<TransactionResponse> {
        return recordedTransactions
            .filter { transaction ->
                !transaction.transactionAt.isBefore(from) && transaction.transactionAt.isBefore(to)
            }.sortedBy { transaction -> transaction.transactionAt }
    }

    override fun settlements(soldDate: LocalDate): List<SettlementResponse> {
        if (!soldDate.isBefore(LocalDate.ofInstant(clock.instant(), SEOUL))) {
            return emptyList()
        }
        return recordedTransactions
            .filter { transaction -> LocalDate.ofInstant(transaction.transactionAt, SEOUL) == soldDate }
            .map { transaction -> settlementOf(transaction, soldDate) }
    }

    protected fun clear() {
        paymentsByOrderId.clear()
        firstResponses.clear()
        recordedTransactions.clear()
        devFaults.clear()
        confirmCalls.set(0)
    }

    private fun settlementOf(transaction: TransactionResponse, soldDate: LocalDate): SettlementResponse {
        val sign = if (transaction.status == DONE) {
            1
        } else {
            -1
        }
        val amount = sign * transaction.amount
        val fees = Math.round(amount * FEE_RATE)
        return SettlementResponse(
            paymentKey = transaction.paymentKey,
            orderId = transaction.orderId,
            transactionKey = transaction.transactionKey,
            amount = amount,
            fees = fees,
            payOutAmount = amount - fees,
            soldDate = soldDate,
        )
    }

    protected fun recordTransaction(payment: Payment, status: String, amount: Long): String {
        val transactionKey = "tx_" + UUID.randomUUID().toString().take(TRANSACTION_KEY_LENGTH)
        recordedTransactions.add(
            TransactionResponse(
                transactionKey = transactionKey,
                paymentKey = payment.paymentKey,
                orderId = payment.orderId,
                status = status,
                amount = amount,
                transactionAt = clock.instant(),
            ),
        )
        return transactionKey
    }

    private fun expire(payment: Payment) {
        val late = clock.instant().isAfter(payment.authenticatedAt.plus(AUTHENTICATION_VALIDITY))
        if (payment.status == IN_PROGRESS && !payment.cardPending && late) {
            payment.status = EXPIRED
        }
    }

    protected fun remember(responseKey: String, block: () -> PaymentLookupResponse): PaymentLookupResponse {
        try {
            val response = block()
            firstResponses[responseKey] = Result.success(response)
            return response
        } catch (exception: TossPaymentsApiException) {
            firstResponses[responseKey] = Result.failure(exception)
            throw exception
        }
    }

    companion object {
        const val IN_PROGRESS = "IN_PROGRESS"
        const val DONE = "DONE"
        const val ABORTED = "ABORTED"
        const val EXPIRED = "EXPIRED"
        const val CANCELED = "CANCELED"
        const val PARTIAL_CANCELED = "PARTIAL_CANCELED"
        const val FEE_RATE = 0.02
        const val TRANSACTION_KEY_LENGTH = 12
        val AUTHENTICATION_VALIDITY: Duration = Duration.ofMinutes(10)
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
