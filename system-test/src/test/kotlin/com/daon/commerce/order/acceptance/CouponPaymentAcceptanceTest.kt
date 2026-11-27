package com.daon.commerce.order.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import com.daon.commerce.system.support.FaultyTossPayments.Fault
import com.daon.commerce.system.support.HttpResult
import com.daon.commerce.system.support.acceptance.PaymentPreparation
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class CouponPaymentAcceptanceTest : AbstractAcceptanceTest() {
    private val customerId = 1L

    @Test
    fun `쿠폰으로 결제하면 쿠폰이 사용되고 결제 완료 알림이 간다`() {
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
        preparation.amount shouldBe 17_000L
        couponStatusFromApi(couponId) shouldBe "RESERVED"

        confirm(orderId, preparation).status shouldBe 200
        schedulerSteps.relayCouponCommands()
        schedulerSteps.relayOrderEvents()
        notificationSteps.dispatchUntilReceived(orderId, count = 1)

        orderSteps.status(orderId) shouldBe "PAID"
        couponStatusFromApi(couponId) shouldBe "USED"
        notificationSteps.list(customerId).single()["message"] as String shouldContain "17000원"
    }

    @Test
    fun `카드가 거절되면 쿠폰이 풀리고 다른 카드로 다시 결제할 수 있다`() {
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

        fakeTossPayments.inject(Fault.DECLINE)
        val firstAttempt = paymentSteps.prepare(
            orderId = orderId,
            userId = customerId,
            couponId = couponId,
        )
        confirm(orderId, firstAttempt).status shouldBe 402
        schedulerSteps.relayCouponCommands()
        couponStatusFromApi(couponId) shouldBe "ISSUED"

        val secondAttempt = paymentSteps.prepare(
            orderId = orderId,
            userId = customerId,
            couponId = couponId,
        )
        (secondAttempt.attemptId == firstAttempt.attemptId) shouldBe false
        confirm(orderId, secondAttempt).status shouldBe 200
        schedulerSteps.relayCouponCommands()
        couponStatusFromApi(couponId) shouldBe "USED"
    }

    @Test
    fun `결제한 주문을 전체 취소하면 환불되고 쿠폰이 돌아온다`() {
        val laptopId = productSteps.create(price = 20_000, stock = 5)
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
        confirm(orderId, preparation)
        schedulerSteps.relayCouponCommands()

        orderSteps.cancel(
            orderId = orderId,
            userId = customerId,
        ) shouldBe 17_000L
        schedulerSteps.relayCouponCommands()

        orderSteps.status(orderId) shouldBe "CANCELED"
        couponStatusFromApi(couponId) shouldBe "ISSUED"
        productSteps.stock(laptopId) shouldBe 5
    }

    @Test
    fun `일부를 먼저 취소하면 쿠폰은 그대로이고 남은 수량까지 취소하면 그때 돌아온다`() {
        val penId = productSteps.create(price = 10_000)
        val couponId = couponSteps.issue(
            templateId = couponSteps.createFixedAmountTemplate(discount = 3_000),
            userId = customerId,
        )
        cartSteps.add(
            userId = customerId,
            productId = penId,
            quantity = 2,
        )
        val orderId = orderSteps.place(customerId)
        val preparation = paymentSteps.prepare(
            orderId = orderId,
            userId = customerId,
            couponId = couponId,
        )
        confirm(orderId, preparation)
        schedulerSteps.relayCouponCommands()
        val itemId = orderSteps.itemIds(orderId).single()

        orderSteps.cancel(
            orderId = orderId,
            userId = customerId,
            quantities = mapOf(itemId to 1),
        ) shouldBe 8_500L
        schedulerSteps.relayCouponCommands()
        couponStatusFromApi(couponId) shouldBe "USED"

        orderSteps.cancel(
            orderId = orderId,
            userId = customerId,
        ) shouldBe 8_500L
        schedulerSteps.relayCouponCommands()
        couponStatusFromApi(couponId) shouldBe "ISSUED"
    }

    private fun couponStatusFromApi(couponId: Long): String {
        return couponSteps.status(
            userId = customerId,
            couponId = couponId,
        )
    }

    private fun confirm(
        orderId: Long,
        preparation: PaymentPreparation,
    ): HttpResult {
        return paymentSteps.confirm(
            orderId = orderId,
            userId = customerId,
            preparation = preparation,
            paymentKey = paymentSteps.authenticateAtCheckout(preparation),
        )
    }
}
