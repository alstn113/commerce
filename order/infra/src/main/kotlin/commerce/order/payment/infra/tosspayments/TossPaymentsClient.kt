package commerce.order.payment.infra.tosspayments

import commerce.order.payment.infra.tosspayments.dto.TossPaymentsPayment
import commerce.order.payment.infra.tosspayments.dto.TossPaymentsSettlement
import commerce.order.payment.infra.tosspayments.dto.TossPaymentsTransaction
import java.time.Instant
import java.time.LocalDate

interface TossPaymentsClient {
    fun confirm(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): TossPaymentsPayment

    fun getByOrderId(orderId: String): TossPaymentsPayment?

    fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): TossPaymentsPayment

    fun transactions(
        from: Instant,
        to: Instant,
    ): List<TossPaymentsTransaction>

    fun settlements(soldDate: LocalDate): List<TossPaymentsSettlement>
}
