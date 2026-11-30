package com.commerce.e2e.steps

import com.commerce.e2e.E2eEnv
import com.commerce.support.Http
import com.commerce.support.HttpResult
import io.kotest.matchers.shouldBe

class PaymentSteps(private val gateway: Http) {
    fun prepare(account: Account, orderId: Long, couponId: Long? = null): PaymentPreparation {
        val response = account.api.post(
            path = "/api/v1/orders/$orderId/payments/prepare",
            body = mapOf("userCouponId" to couponId),
        )
        response.status shouldBe 200
        return PaymentPreparation(
            attemptId = response.map["attemptId"] as String,
            amount = (response.map["amount"] as Number).toLong(),
        )
    }

    fun authenticateAtCheckout(preparation: PaymentPreparation): String {
        return E2eEnv.fakePg.authenticate(attemptId = preparation.attemptId, amount = preparation.amount)
    }

    fun confirm(
        account: Account,
        orderId: Long,
        preparation: PaymentPreparation,
        paymentKey: String,
    ): HttpResult {
        return account.api.post(
            path = "/api/v1/orders/$orderId/payments/confirm",
            body = mapOf(
                "paymentKey" to paymentKey,
                "paymentAttemptId" to preparation.attemptId,
                "amount" to preparation.amount,
            ),
        )
    }

    fun receiveWebhook(preparation: PaymentPreparation): HttpResult {
        return gateway.post(
            path = "/api/v1/webhooks/toss",
            body = mapOf(
                "eventType" to "PAYMENT_STATUS_CHANGED",
                "data" to mapOf("orderId" to preparation.attemptId, "status" to "DONE"),
            ),
        )
    }
}
