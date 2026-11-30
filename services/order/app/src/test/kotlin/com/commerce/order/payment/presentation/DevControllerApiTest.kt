package com.commerce.order.payment.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.payment.infra.tosspayments.PgTimeoutException
import com.commerce.order.payment.infra.tosspayments.TossPaymentsApiException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DevControllerApiTest : OrderIntegrationTest() {
    private fun authenticate(attemptId: String): String {
        val response = orderApi.post("/dev/toss/authenticate", mapOf("orderId" to attemptId, "amount" to AMOUNT))
        response.status shouldBe 200
        return response.map["paymentKey"] as String
    }

    @Test
    fun `카드 거절을 걸면 다음 승인 한 번이 403으로 거절되고 대기 건수가 0이 된다`() {
        orderApi.post("/dev/toss/faults", mapOf("fault" to "DECLINE")).map["pending"] shouldBe 1
        orderApi.get("/dev/toss/faults").map["pending"] shouldBe 1
        val paymentKey = authenticate("attempt-1")

        val declined = shouldThrow<TossPaymentsApiException> {
            fakeTossPayments.confirm(paymentKey, "attempt-1", AMOUNT, "key-1")
        }

        declined.httpStatus shouldBe 403
        orderApi.get("/dev/toss/faults").map["pending"] shouldBe 0
    }

    @Test
    fun `승인 뒤 응답 유실을 걸면 승인은 끝났는데 호출은 시간 초과로 끝난다`() {
        orderApi.post("/dev/toss/faults", mapOf("fault" to "TIMEOUT_AFTER_APPROVE")).status shouldBe 200
        val paymentKey = authenticate("attempt-1")

        shouldThrow<PgTimeoutException> { fakeTossPayments.confirm(paymentKey, "attempt-1", AMOUNT, "key-1") }

        checkNotNull(fakeTossPayments.getByOrderId("attempt-1")).status shouldBe "DONE"
        orderApi.get("/dev/toss/faults").map["pending"] shouldBe 0
    }

    @Test
    fun `취소한 금액은 결제 시도 id로 읽고 없는 결제는 0원이다`() {
        val paymentKey = authenticate("attempt-1")
        fakeTossPayments.confirm(paymentKey, "attempt-1", AMOUNT, "key-1")
        fakeTossPayments.cancel(paymentKey, "고객 변심", CANCELED_AMOUNT, "cancel-1")

        (orderApi.get("/dev/toss/payments/attempt-1").map["canceledAmount"] as Number).toLong() shouldBe
            CANCELED_AMOUNT
        (orderApi.get("/dev/toss/payments/unknown").map["canceledAmount"] as Number).toLong() shouldBe 0L
    }

    companion object {
        private const val AMOUNT = 20_000L
        private const val CANCELED_AMOUNT = 5_000L
    }
}
