package commerce.order.payment.infra.tosspayments.dto

import java.time.LocalDate

data class TossPaymentsSettlement(
    val paymentKey: String,
    val orderId: String,
    val transactionKey: String,
    val amount: Long,
    val fees: Long,
    val payOutAmount: Long,
    val soldDate: LocalDate,
)
