package com.commerce.order.payment.application

import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.payment.domain.PgSettlement
import com.commerce.order.payment.domain.PgTransaction
import java.time.Instant
import java.time.LocalDate

interface PaymentGateway {
    fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome

    // 왜: 결제위젯 키로는 orderId 조회를 못 하므로 paymentKey로 조회하고, 다른 결제를 가리키면(orderId 불일치) 모름으로 본다
    fun outcomeOf(paymentKey: String, attemptId: String): PaymentOutcome?

    fun cancel(
        paymentKey: String,
        reason: String,
        amount: Long,
        idempotencyKey: String,
    )

    fun snapshot(attemptId: String): PgPayment?

    fun transactions(from: Instant, to: Instant): List<PgTransaction>

    fun settlements(soldDate: LocalDate): List<PgSettlement>
}
