package com.commerce.order.payment.application

import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.payment.domain.PgSettlement
import com.commerce.order.payment.domain.PgTransaction
import java.time.Instant
import java.time.LocalDate

interface PaymentGateway {
    fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome

    // 왜: 같은 멱등키로 승인을 재시도해도 되는 미조회·승인 전 결과(null)와 사람이 확인할 불일치(UNKNOWN)를 구분한다.
    fun outcomeOf(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome?

    fun cancel(
        attemptId: String,
        paymentKey: String,
        reason: String,
        amount: Long,
        idempotencyKey: String,
    ): Boolean

    fun snapshot(attemptId: String): PgPayment?

    fun transactions(from: Instant, to: Instant): List<PgTransaction>

    fun settlements(soldDate: LocalDate): List<PgSettlement>
}
