package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import com.daon.commerce.system.support.HttpResult
import io.kotest.matchers.shouldBe

class 결제Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun 준비한다(
        주문ID: Long,
        사용자: Long,
        쿠폰ID: Long? = null,
    ): 결제준비 {
        val response = acceptanceTest.orderApi.asUser(사용자).post(
            path = "/orders/$주문ID/payments/prepare",
            body = mapOf("userCouponId" to 쿠폰ID),
        )
        response.status shouldBe 200
        return 결제준비(
            시도ID = response.map["attemptId"] as String,
            금액 = (response.map["amount"] as Number).toLong(),
        )
    }

    fun 결제창에서_인증한다(준비: 결제준비): String {
        return acceptanceTest.fakeTossPayments.authenticate(
            orderId = 준비.시도ID,
            amount = 준비.금액,
        )
    }

    fun 승인한다(
        주문ID: Long,
        사용자: Long,
        준비: 결제준비,
        paymentKey: String,
    ): HttpResult {
        return acceptanceTest.orderApi.asUser(사용자).post(
            path = "/orders/$주문ID/payments/confirm",
            body = mapOf(
                "paymentKey" to paymentKey,
                "paymentAttemptId" to 준비.시도ID,
                "amount" to 준비.금액,
            ),
        )
    }

    fun 웹훅을_받는다(준비: 결제준비): HttpResult {
        return acceptanceTest.orderApi.post(
            path = "/webhooks/toss",
            body = mapOf(
                "eventType" to "PAYMENT_STATUS_CHANGED",
                "data" to mapOf("orderId" to 준비.시도ID, "status" to "DONE"),
            ),
        )
    }
}
