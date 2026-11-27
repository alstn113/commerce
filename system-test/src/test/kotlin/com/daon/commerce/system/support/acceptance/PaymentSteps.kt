package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import com.daon.commerce.system.support.HttpResult
import io.kotest.matchers.shouldBe

class PaymentSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun prepare(
        orderId: Long,
        userId: Long,
        couponId: Long? = null,
    ): PaymentPreparation {
        val response = acceptanceTest.orderApi.asUser(userId).post(
            path = "/orders/$orderId/payments/prepare",
            body = mapOf("userCouponId" to couponId),
        )
        response.status shouldBe 200
        return PaymentPreparation(
            attemptId = response.map["attemptId"] as String,
            amount = (response.map["amount"] as Number).toLong(),
        )
    }

    fun authenticateAtCheckout(preparation: PaymentPreparation): String {
        return acceptanceTest.fakeTossPayments.authenticate(
            orderId = preparation.attemptId,
            amount = preparation.amount,
        )
    }

    fun confirm(
        orderId: Long,
        userId: Long,
        preparation: PaymentPreparation,
        paymentKey: String,
    ): HttpResult {
        return acceptanceTest.orderApi.asUser(userId).post(
            path = "/orders/$orderId/payments/confirm",
            body = mapOf(
                "paymentKey" to paymentKey,
                "paymentAttemptId" to preparation.attemptId,
                "amount" to preparation.amount,
            ),
        )
    }

    fun receiveWebhook(preparation: PaymentPreparation): HttpResult {
        return acceptanceTest.orderApi.post(
            path = "/webhooks/toss",
            body = mapOf(
                "eventType" to "PAYMENT_STATUS_CHANGED",
                "data" to mapOf("orderId" to preparation.attemptId, "status" to "DONE"),
            ),
        )
    }
}
