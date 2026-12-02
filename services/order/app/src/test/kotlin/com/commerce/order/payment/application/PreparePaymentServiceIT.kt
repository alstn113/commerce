package com.commerce.order.payment.application

import com.commerce.order.CouponSimulator
import com.commerce.order.FaultyCouponClient.Mode
import com.commerce.order.FaultyCouponClient.Operation
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.support.Http
import com.commerce.support.InternalService
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PreparePaymentServiceIT : OrderIntegrationTest() {
    @Test
    fun `쿠폰이 최소 주문 금액을 못 채워 거절하면 시도를 닫고 쿠폰 없이 다시 결제할 수 있다`() {
        val productId = product(9_000)
        val userCouponId = issued(
            templateId = template(min = 10_000),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "MIN_ORDER_AMOUNT_NOT_MET"
        couponStatus(userCouponId) shouldBe "ISSUED"
        attempts(orderId).single().status shouldBe "CLOSED"
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAID"
    }

    @Test
    fun `쿠폰 서비스가 응답하지 않으면 결제로 가지 않고 해제 확인 뒤 쿠폰 없이 결제하게 한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponClient.fail(operation = Operation.RESERVE, mode = Mode.FAIL_BEFORE)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "COUPON_UNAVAILABLE"
        fakeTossPayments.confirmCalls.get() shouldBe 0
        relayAll()
        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAID"
    }

    @Test
    fun `예약 응답을 잃어도 같은 usageId의 해제로 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponClient.fail(operation = Operation.RESERVE, mode = Mode.LOSE_RESPONSE)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "COUPON_UNAVAILABLE"
        couponStatus(userCouponId) shouldBe "RESERVED"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `해제가 먼저 도착한 시도의 늦은 예약은 묘비 때문에 거부된다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponClient.fail(operation = Operation.RESERVE, mode = Mode.FAIL_BEFORE)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        )
        relayAll()
        usageStatus("${prepared.attemptId}_$userCouponId") shouldBe "RELEASED"

        val simulator = Http(headers = mapOf("X-Internal-Service-Token" to InternalService.TOKEN)) {
            CouponSimulator.url
        }
        val late = simulator.post(
            "/internal/v1/coupons/$userCouponId/reserve",
            mapOf(
                "orderId" to orderId,
                "paymentAttemptId" to prepared.attemptId,
                "userId" to 1,
                "finalOrderAmount" to 20_000,
            ),
        )
        late.status shouldBe 409
        late.map["code"] shouldBe "USAGE_CLOSED"
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `할인이 주문 금액 전부면 0원 결제로 보내지 않고 쿠폰을 풀어 준다`() {
        val userCouponId = issued(
            templateId = template(value = 20_000, min = 0),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "AMOUNT_TOO_SMALL"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
