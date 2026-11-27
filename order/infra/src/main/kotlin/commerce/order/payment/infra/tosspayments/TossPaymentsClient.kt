package commerce.order.payment.infra.tosspayments

import commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import commerce.order.payment.infra.tosspayments.dto.SettlementResponse
import commerce.order.payment.infra.tosspayments.dto.TransactionResponse
import java.time.Instant
import java.time.LocalDate

interface TossPaymentsClient {
    fun confirm(
        paymentKey: String,
        orderId: String,
        amount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse

    fun getByOrderId(orderId: String): PaymentLookupResponse?

    fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse

    fun transactions(
        from: Instant,
        to: Instant,
    ): List<TransactionResponse>

    fun settlements(soldDate: LocalDate): List<SettlementResponse>
}
