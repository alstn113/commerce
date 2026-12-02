package com.commerce.order.payment.infra.tosspayments

import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import com.commerce.order.payment.infra.tosspayments.dto.SettlementResponse
import com.commerce.order.payment.infra.tosspayments.dto.TransactionResponse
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

    fun getByPaymentKey(paymentKey: String): PaymentLookupResponse?

    fun cancel(
        paymentKey: String,
        cancelReason: String,
        cancelAmount: Long,
        idempotencyKey: String,
    ): PaymentLookupResponse

    fun transactions(from: Instant, to: Instant): List<TransactionResponse>

    fun settlements(soldDate: LocalDate): List<SettlementResponse>
}
