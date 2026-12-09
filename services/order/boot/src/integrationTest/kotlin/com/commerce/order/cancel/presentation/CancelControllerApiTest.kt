package com.commerce.order.cancel.presentation

import com.commerce.order.OrderIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class CancelControllerApiTest : OrderIntegrationTest() {
    @Test
    fun `Idempotency-Key 헤더가 없으면 400과 BAD_REQUEST를 주고 취소하지 않는다`() {
        val (orderId, _) = paidOrder(null, product(10_000) to 1)

        val response = orderApi.asUser(1).post("/api/v1/orders/$orderId/cancel", mapOf<String, Any?>())

        response.status shouldBe 400
        response.map["code"] shouldBe "BAD_REQUEST"
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `Idempotency-Key가 비었거나 64자를 넘으면 400과 BAD_REQUEST를 주고 취소하지 않는다`() {
        val (orderId, _) = paidOrder(null, product(10_000) to 1)

        listOf("", "k".repeat(65)).forEach { key ->
            val response = orderApi
                .asUser(1)
                .withHeader("Idempotency-Key", key)
                .post("/api/v1/orders/$orderId/cancel", mapOf<String, Any?>())

            response.status shouldBe 400
            response.map["code"] shouldBe "BAD_REQUEST"
        }
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `같은 키와 같은 본문은 같은 환불액을 주고 같은 키에 다른 본문이면 409와 IDEMPOTENCY_KEY_REUSED를 준다`() {
        val (orderId, _) = paidOrder(null, product(1_000) to 3)
        val itemId = units(orderId).first().orderItemId
        val api = orderApi
            .asUser(1)
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
        val path = "/api/v1/orders/$orderId/cancel"

        api.post(path, mapOf("quantities" to mapOf("$itemId" to 1))).map["refund"] shouldBe 1_000
        api.post(path, mapOf("quantities" to mapOf("$itemId" to 1))).map["refund"] shouldBe 1_000
        val reused = api.post(path, mapOf("quantities" to mapOf("$itemId" to 2)))

        reused.status shouldBe 409
        reused.map["code"] shouldBe "IDEMPOTENCY_KEY_REUSED"
        units(orderId).count { unit -> unit.canceled } shouldBe 1
    }
}
