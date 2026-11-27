package com.daon.commerce.order.payment.application.port

import com.daon.commerce.order.payment.domain.PaymentOutcome
import com.daon.commerce.order.payment.domain.PgPayment
import com.daon.commerce.order.payment.domain.PgSettlement
import com.daon.commerce.order.payment.domain.PgTransaction
import java.time.Instant
import java.time.LocalDate

interface PaymentGatewayPort {
    fun confirm(
        paymentKey: String,
        attemptId: String,
        amount: Long,
    ): PaymentOutcome

    fun outcomeOf(attemptId: String): PaymentOutcome?

    fun cancel(
        paymentKey: String,
        reason: String,
        amount: Long,
        idempotencyKey: String,
    )

    fun snapshot(attemptId: String): PgPayment?

    fun transactions(
        from: Instant,
        to: Instant,
    ): List<PgTransaction>

    fun settlements(soldDate: LocalDate): List<PgSettlement>
}
