package com.daon.commerce.order.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import com.daon.commerce.system.support.FaultyTossPayments.Fault
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PaymentUnknownAcceptanceTest : AbstractAcceptanceTest() {
    @Test
    fun `승인 응답을 잃어도 쿠폰은 예약된 채 기다리고 웹훅이 오면 결제와 쿠폰 확정이 끝난다`() {
        val customerId = 1L
        val laptopId = productSteps.create(price = 20_000)
        val couponId = couponSteps.issue(
            templateId = couponSteps.createFixedAmountTemplate(discount = 3_000),
            userId = customerId,
        )
        cartSteps.add(
            userId = customerId,
            productId = laptopId,
            quantity = 1,
        )
        val orderId = orderSteps.place(customerId)
        val preparation = paymentSteps.prepare(
            orderId = orderId,
            userId = customerId,
            couponId = couponId,
        )

        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        paymentSteps.confirm(
            orderId = orderId,
            userId = customerId,
            preparation = preparation,
            paymentKey = paymentSteps.authenticateAtCheckout(preparation),
        ).status shouldBe 202
        orderSteps.status(orderId) shouldBe "PAYING"
        couponSteps.status(
            userId = customerId,
            couponId = couponId,
        ) shouldBe "RESERVED"

        repeat(2) {
            paymentSteps.receiveWebhook(preparation).status shouldBe 200
        }
        schedulerSteps.relayCouponCommands()
        schedulerSteps.relayOrderEvents()
        notificationSteps.dispatchUntilReceived(orderId, count = 1)

        orderSteps.status(orderId) shouldBe "PAID"
        couponSteps.status(
            userId = customerId,
            couponId = couponId,
        ) shouldBe "USED"
        notificationSteps.list(customerId).map { notification -> notification["type"] } shouldContainExactly
            listOf("ORDER_PAID")
    }
}
