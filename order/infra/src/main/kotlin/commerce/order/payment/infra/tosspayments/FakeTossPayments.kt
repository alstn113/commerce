package commerce.order.payment.infra.tosspayments

import commerce.order.payment.infra.tosspayments.dto.TossPaymentsPayment
import commerce.order.payment.infra.tosspayments.dto.TossPaymentsSettlement
import commerce.order.payment.infra.tosspayments.dto.TossPaymentsTransaction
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

class FakeTossPayments(
    private val clock: Clock,
    private val latency: Duration = Duration.ZERO,
) : TossPaymentsClient {
    enum class Fault {
        DECLINE,
        TIMEOUT_BEFORE,
        TIMEOUT_AFTER_APPROVE,
        PROCESSING,
        PROVIDER_ERROR,
        CARD_COMPANY_TIMEOUT,
        CARD_COMPANY_REJECT,
    }

    private class Payment(
        val paymentKey: String,
        val orderId: String,
        val amount: Long,
        val authenticatedAt: Instant,
    ) {
        var status = IN_PROGRESS
        var canceled = 0L
        var cardPending = false

        fun toTossPayment(): TossPaymentsPayment {
            return TossPaymentsPayment(
                paymentKey = paymentKey,
                orderId = orderId,
                status = status,
                totalAmount = amount,
                balanceAmount = amount - canceled,
            )
        }
    }

    private val recordedTransactions = CopyOnWriteArrayList<TossPaymentsTransaction>()
    private val paymentsByOrderId = ConcurrentHashMap<String, Payment>()
    private val firstResponses = ConcurrentHashMap<String, Result<TossPaymentsPayment>>()
    private val faults = ConcurrentLinkedQueue<Fault>()
    val confirmCalls = AtomicInteger()
    val lookups = AtomicInteger()

    @Volatile var down = false

    @Volatile var lookupDown = false

    fun inject(vararg injected: Fault): Boolean {
        return faults.addAll(injected)
    }

    fun pendingFaults(): Int {
        return faults.size
    }

    fun canceledAmount(orderId: String): Long {
        return paymentsByOrderId[orderId]?.canceled ?: 0
    }

    fun reset() {
        paymentsByOrderId.clear()
        firstResponses.clear()
        faults.clear()
        recordedTransactions.clear()
        confirmCalls.set(0)
        lookups.set(0)
        down = false
        lookupDown = false
    }

    @Synchronized
    fun resolveCardCompany(
        orderId: String,
        approved: Boolean,
    ) {
        val payment = checkNotNull(paymentsByOrderId[orderId])
        check(payment.cardPending)
        payment.cardPending = false
        payment.status = if (approved) {
            DONE
        } else {
            ABORTED
        }
        if (approved) {
            recordTransaction(
                payment = payment,
                status = DONE,
                amount = payment.amount,
            )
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

    fun authenticate(
        orderId: String,
        amount: Long,
    ): String {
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
    ): TossPaymentsPayment {
        if (!latency.isZero) {
            Thread.sleep(latency.toMillis())
        }
        return synchronized(this) {
            confirmLocked(
                paymentKey = paymentKey,
                orderId = orderId,
                amount = amount,
                idempotencyKey = idempotencyKey,
            )
        }
    }

    private fun confirmLocked(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): TossPaymentsPayment {
        confirmCalls.incrementAndGet()
        if (down) {
            throw PgTimeoutException()
        }
        val responseKey = "confirm|$idempotencyKey"
        firstResponses[responseKey]?.let { firstResponse -> return firstResponse.getOrThrow() }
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

            null -> Unit
        }
        return remember(responseKey) {
            approve(
                paymentKey = paymentKey,
                orderId = orderId,
                amount = amount,
            )
        }
    }

    private fun approve(
        paymentKey: String,
        orderId: String,
        amount: Long,
    ): TossPaymentsPayment {
        val payment = paymentsByOrderId[orderId]?.takeIf { found -> found.paymentKey == paymentKey }
            ?: throw TossPaymentsApiException(404, "NOT_FOUND_PAYMENT_SESSION")
        expireIfLate(payment)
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
        return payment.toTossPayment()
    }

    override fun getByOrderId(orderId: String): TossPaymentsPayment? {
        lookups.incrementAndGet()
        if (down || lookupDown) {
            throw PgTimeoutException()
        }
        val payment = paymentsByOrderId[orderId] ?: return null
        expireIfLate(payment)
        return payment.toTossPayment()
    }

    @Synchronized
    override fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): TossPaymentsPayment {
        val responseKey = "cancel|$idempotencyKey"
        firstResponses[responseKey]?.let { firstResponse -> return firstResponse.getOrThrow() }
        return remember(responseKey) {
            cancelPayment(
                paymentKey = paymentKey,
                cancelReason = cancelReason,
                cancelAmount = cancelAmount,
            )
        }
    }

    private fun cancelPayment(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
    ): TossPaymentsPayment {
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
        recordTransaction(
            payment = payment,
            status = payment.status,
            amount = cancelAmount,
        )
        return payment.toTossPayment()
    }

    override fun transactions(
        from: Instant,
        to: Instant,
    ): List<TossPaymentsTransaction> {
        if (down) {
            throw PgTimeoutException()
        }
        return recordedTransactions
            .filter { transaction ->
                !transaction.transactionAt.isBefore(from) && transaction.transactionAt.isBefore(to)
            }
            .sortedBy { transaction -> transaction.transactionAt }
    }

    override fun settlements(soldDate: LocalDate): List<TossPaymentsSettlement> {
        if (!soldDate.isBefore(LocalDate.ofInstant(clock.instant(), SEOUL))) {
            return emptyList()
        }
        return recordedTransactions
            .filter { transaction -> LocalDate.ofInstant(transaction.transactionAt, SEOUL) == soldDate }
            .map { transaction -> settlementOf(transaction, soldDate) }
    }

    private fun settlementOf(
        transaction: TossPaymentsTransaction,
        soldDate: LocalDate,
    ): TossPaymentsSettlement {
        val sign = if (transaction.status == DONE) {
            1
        } else {
            -1
        }
        val amount = sign * transaction.amount
        val fees = Math.round(amount * FEE_RATE)
        return TossPaymentsSettlement(
            paymentKey = transaction.paymentKey,
            orderId = transaction.orderId,
            transactionKey = transaction.transactionKey,
            amount = amount,
            fees = fees,
            payOutAmount = amount - fees,
            soldDate = soldDate,
        )
    }

    private fun recordTransaction(
        payment: Payment,
        status: String,
        amount: Long,
    ) {
        recordedTransactions.add(
            TossPaymentsTransaction(
                transactionKey = "tx_" + UUID.randomUUID().toString().take(TRANSACTION_KEY_LENGTH),
                paymentKey = payment.paymentKey,
                orderId = payment.orderId,
                status = status,
                amount = amount,
                transactionAt = clock.instant(),
            ),
        )
    }

    private fun expireIfLate(payment: Payment) {
        val late = clock.instant().isAfter(payment.authenticatedAt.plus(AUTHENTICATION_VALIDITY))
        if (payment.status == IN_PROGRESS && !payment.cardPending && late) {
            payment.status = EXPIRED
        }
    }

    private fun remember(
        key: String,
        block: () -> TossPaymentsPayment,
    ): TossPaymentsPayment {
        val response = runCatching(block)
        firstResponses[key] = response
        return response.getOrThrow()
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
