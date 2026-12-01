package com.commerce.order.payment.presentation

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class TossPaymentsWebhookControllerApiTest : OrderIntegrationTest() {
    @Test
    fun `웹훅 본문의 상태는 믿지 않고 조회로 확인하며 일곱 번 와도 한 번만 반영한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val result = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        val hook = mapOf(
            "eventType" to "PAYMENT_STATUS_CHANGED",
            "data" to mapOf("orderId" to result.attemptId, "status" to "ABORTED"),
        )
        val lookupsBefore = fakeTossPayments.lookups.get()
        repeat(7) {
            orderApi.post("/api/v1/webhooks/toss", hook).status shouldBe 200
        }
        orderStatus(orderId) shouldBe "PAID"
        outboxRows().count { row -> row.first == "confirm" } shouldBe 1
        fakeTossPayments.lookups.get() shouldBe lookupsBefore + 1
    }

    @Test
    fun `우리 결제 시도가 아닌 orderId의 웹훅은 PG를 조회하지 않고 200만 준다`() {
        val hook = mapOf(
            "eventType" to "PAYMENT_STATUS_CHANGED",
            "data" to mapOf("orderId" to "unknown-attempt", "status" to "DONE"),
        )
        orderApi.post("/api/v1/webhooks/toss", hook).status shouldBe 200
        fakeTossPayments.lookups.get() shouldBe 0
    }

    @Test
    fun `모르는 사건 종류는 200만 주고 아무것도 바꾸지 않는다`() {
        val hook = mapOf("eventType" to "DEPOSIT_CALLBACK", "data" to mapOf("orderId" to "x"))
        orderApi.post("/api/v1/webhooks/toss", hook).status shouldBe 200
    }

    @Test
    fun `모르는 사건의 data가 객체가 아니어도 200만 준다`() {
        val hook = mapOf("eventType" to "UNRECOGNIZED", "data" to emptyList<Any>())
        orderApi.post("/api/v1/webhooks/toss", hook).status shouldBe 200
    }
}
