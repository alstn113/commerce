package commerce.order.payment.infra.toss

import commerce.order.payment.infra.toss.dto.TossPayment
import commerce.order.payment.infra.toss.dto.TossSettlement
import commerce.order.payment.infra.toss.dto.TossTransaction
import java.time.Instant
import java.time.LocalDate

interface TossPaymentsClient {
    fun confirm(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): TossPayment

    fun getByOrderId(orderId: String): TossPayment?

    fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): TossPayment

    fun transactions(
        from: Instant,
        to: Instant,
    ): List<TossTransaction>

    fun settlements(soldDate: LocalDate): List<TossSettlement>
}
