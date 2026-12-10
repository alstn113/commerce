package com.commerce.order.cancel.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.product.application.dto.NewSku
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class CancelHeldOrdersServiceIT : OrderIntegrationTest() {
    @Test
    fun `쿠폰 확정이 거절된 주문은 승인을 취소하고 쿠폰을 푼다`() {
        val productId = product(20_000, availableQuantity = 5)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).attemptId!!
        replaceConfirmDiscount(2999)
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"
        usageStatus("${attemptId}_$userCouponId") shouldBe "CONFIRM_REJECTED"

        cancelHeldOrdersService()
        orderStatus(orderId) shouldBe "CANCELED"
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        relayAll()
        usageStatus("${attemptId}_$userCouponId") shouldBe "RELEASED"
        couponStatus(userCouponId) shouldBe "ISSUED"
        availableQuantity(productId) shouldBe 5
    }

    @Test
    fun `일부 취소된 주문이 보류되면 남은 금액만 승인 취소한다`() {
        val userCouponId = issued(
            templateId = template(value = 3_000),
            userId = 1,
        )
        val orderId = orderOf(1, product(10_000) to 2)
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).attemptId!!
        relayAll()
        val itemId = units(orderId).first().orderItemId
        val refunded = cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(itemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        replaceConfirmDiscount(1)
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"

        cancelHeldOrdersService()
        orderStatus(orderId) shouldBe "CANCELED"
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        refunded shouldBe 8_500L
    }

    @Test
    fun `보류 주문의 승인 취소 사건에는 승인 시각과 남은 수량만 실린다`() {
        val productId = product(10_000)
        val userCouponId = issued(
            templateId = template(value = 3_000),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 3)
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        val paidAt = approvedAt(orderId)
        relayAll()
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(units(orderId).first().orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        replaceConfirmDiscount(1)
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"

        cancelHeldOrdersService()

        val data = orderEventData(orderId = orderId, type = "ORDER_CANCELED").single()
        data.get("reason").asString() shouldBe "COUPON_CONFIRM_REJECTED"
        data.get("paidAt").asString() shouldBe paidAt.toString()
        eventItems(data) shouldBe listOf(productId to 2)
    }

    @Test
    fun `다른 경로가 이미 전액 취소한 결제는 보류 취소가 성공으로 보고 주문을 닫는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).attemptId!!
        replaceConfirmDiscount(1)
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"
        fakeTossPayments.cancel(
            paymentKey = paymentKey(attemptId),
            cancelReason = "운영자 수동 취소",
            cancelAmount = 17_000,
            idempotencyKey = "manual:1",
        )
        cancelHeldOrdersService()
        orderStatus(orderId) shouldBe "CANCELED"
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
    }

    @Test
    fun `보류 취소는 남은 수량까지 카운터에 더해 전체와 같게 한다`() {
        val userCouponId = issued(
            templateId = template(value = 3_000),
            userId = 1,
        )
        val orderId = orderOf(1, product(10_000) to 3)
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(units(orderId).first().orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe 9_000L
        listedOrder(orderId).canceledUnitCount shouldBe 1
        listedOrder(orderId).canceledAmount shouldBe 9_000L
        replaceConfirmDiscount(1)
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"
        listedOrder(orderId).canceledUnitCount shouldBe 1

        cancelHeldOrdersService()

        val listed = listedOrder(orderId)
        listed.status shouldBe "CANCELED"
        listed.canceledUnitCount shouldBe 3
        listed.canceledAmount shouldBe 27_000L
        listed.amountAfterDiscount shouldBe 27_000L
    }

    @Test
    fun `일부 취소 뒤 보류된 주문의 승인 취소는 남은 수량의 SKU로만 재고를 돌려준다`() {
        val created = productWithSkus(
            listOf(
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "파랑", secondOptionValue = "M"),
            ),
        )
        val (redMedium, blueMedium) = created.skuIds
        addCartItemService(AddCartItemCommand(userId = 1, skuId = redMedium, quantity = 1))
        addCartItemService(AddCartItemCommand(userId = 1, skuId = blueMedium, quantity = 2))
        val orderId = placeWholeCart(1)
        val userCouponId = issued(
            templateId = template(value = 3_000),
            userId = 1,
        )
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        val redItemId = orderResultOf(orderId).items.single { item -> item.skuId == redMedium }
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(redItemId.itemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 3
        replaceConfirmDiscount(1)
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"

        cancelHeldOrdersService()

        orderStatus(orderId) shouldBe "CANCELED"
        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 5
    }

    @Test
    fun `보류 주문의 승인 취소 응답을 잃으면 재실행이 재고와 쿠폰을 한 번씩 돌려준다`() {
        val productId = product(20_000, availableQuantity = 1)
        val couponId = issued(templateId = template(), userId = 1)
        val orderId = orderOf(1, productId to 1)
        val attemptId = checkNotNull(pay(orderId = orderId, userId = 1, userCouponId = couponId).attemptId)
        replaceConfirmDiscount(2_999)
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"

        fakeTossPayments.loseNextCancelResponse = true
        cancelHeldOrdersService()

        orderStatus(orderId) shouldBe "HOLD"
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        availableQuantity(productId) shouldBe 0
        orderEventData(orderId, "ORDER_CANCELED") shouldBe emptyList()

        cancelHeldOrdersService()
        cancelHeldOrdersService()
        relayAll()

        orderStatus(orderId) shouldBe "CANCELED"
        fakeTossPayments.canceledAmount(attemptId) shouldBe 17_000L
        availableQuantity(productId) shouldBe 1
        usageStatus("${attemptId}_$couponId") shouldBe "RELEASED"
        couponStatus(couponId) shouldBe "ISSUED"
        orderEventData(orderId, "ORDER_CANCELED").size shouldBe 1
    }

    private fun replaceConfirmDiscount(discountAmount: Long) {
        orderDatabase
            .sql("UPDATE coupon_usage_commands SET payload = ? WHERE command = 'confirm'")
            .param("{\"discountAmount\":$discountAmount,\"seq\":2}")
            .update()
    }
}
