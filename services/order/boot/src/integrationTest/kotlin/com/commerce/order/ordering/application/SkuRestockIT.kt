package com.commerce.order.ordering.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.cart.application.dto.CartQuery
import com.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.exception.OutOfStockException
import com.commerce.order.product.application.dto.NewSku
import com.commerce.support.TestClock
import com.commerce.support.concurrently
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

class SkuRestockIT : OrderIntegrationTest() {
    private data class RedAndBlue(val productId: Long, val redMedium: Long, val blueMedium: Long)

    private fun redAndBlue(availableQuantity: Int = 5): RedAndBlue {
        val created = productWithSkus(
            listOf(
                NewSku(
                    price = 10_000,
                    availableQuantity = availableQuantity,
                    firstOptionValue = "빨강",
                    secondOptionValue = "M",
                ),
                NewSku(
                    price = 12_000,
                    availableQuantity = availableQuantity,
                    firstOptionValue = "파랑",
                    secondOptionValue = "M",
                ),
            ),
        )
        check(created.productId !in created.skuIds)
        return RedAndBlue(
            productId = created.productId,
            redMedium = created.skuIds[0],
            blueMedium = created.skuIds[1],
        )
    }

    private fun addToCart(userId: Long, skuId: Long, quantity: Int) {
        addCartItemService(
            AddCartItemCommand(
                userId = userId,
                skuId = skuId,
                quantity = quantity,
            ),
        )
    }

    @Test
    fun `주문하면 담은 SKU의 재고만 줄고 품목에 SKU와 옵션 요약이 남는다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = blueMedium, quantity = 2)

        val orderId = placeWholeCart(1)

        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 3
        val item = orderResultOf(orderId).items.single()
        item.skuId shouldBe blueMedium
        item.productId shouldBe productId
        item.optionSummary shouldBe "색상: 파랑 / 사이즈: M"
        item.unitPrice shouldBe 12_000
    }

    @Test
    fun `빨강 M을 부분 취소하면 빨강 M만 돌아오고 파랑 M은 그대로이며 사건은 상품별로 합친다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = redMedium, quantity = 1)
        addToCart(userId = 1, skuId = blueMedium, quantity = 1)
        val orderId = placeWholeCart(1)
        pay(orderId = orderId, userId = 1).code shouldBe "PAID"
        skuStock(redMedium) shouldBe 4
        skuStock(blueMedium) shouldBe 4
        val redItemId = orderResultOf(orderId)
            .items
            .single { item ->
                item.skuId == redMedium
            }.itemId

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(redItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )

        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 4
        eventItems(orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").single()) shouldBe
            listOf(productId to 1)
    }

    @Test
    fun `전체 취소하면 주문한 SKU마다 수량만큼 돌아오고 사건은 상품 하나로 합친다`() {
        val (productId, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = redMedium, quantity = 2)
        addToCart(userId = 1, skuId = blueMedium, quantity = 3)
        val orderId = placeWholeCart(1)
        pay(orderId = orderId, userId = 1).code shouldBe "PAID"

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )

        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 5
        eventItems(orderEventData(orderId = orderId, type = "ORDER_CANCELED").single()) shouldBe
            listOf(productId to 5)
    }

    @Test
    fun `결제 기한이 지나 만료되면 주문한 SKU만 돌아온다`() {
        val (_, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = redMedium, quantity = 2)
        val orderId = placeWholeCart(1)
        skuStock(redMedium) shouldBe 3

        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()

        orderStatus(orderId) shouldBe "EXPIRED"
        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 5
    }

    @Test
    fun `다른 SKU로 다시 주문하면 이전 주문의 SKU가 돌아오고 새 주문의 SKU만 줄어든다`() {
        val (_, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = redMedium, quantity = 2)
        val firstOrderId = placeWholeCart(1)
        changeCartItemQuantityService(
            ChangeCartItemQuantityCommand(
                userId = 1,
                skuId = redMedium,
                quantity = 0,
            ),
        )
        addToCart(userId = 1, skuId = blueMedium, quantity = 4)

        val secondOrderId = placeWholeCart(1)

        orderStatus(firstOrderId) shouldBe "EXPIRED"
        orderStatus(secondOrderId) shouldBe "PENDING"
        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 1
    }

    @Test
    fun `결제가 끝나면 장바구니의 두 줄이 SKU별로 각각 줄어든다`() {
        val (_, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = redMedium, quantity = 2)
        addToCart(userId = 1, skuId = blueMedium, quantity = 3)
        val orderId = placeWholeCart(1)
        addToCart(userId = 1, skuId = redMedium, quantity = 1)
        addToCart(userId = 1, skuId = blueMedium, quantity = 2)

        pay(orderId = orderId, userId = 1).code shouldBe "PAID"

        getCartService(CartQuery(userId = 1)).map { line -> line.skuId to line.quantity } shouldBe
            listOf(redMedium to 1, blueMedium to 2)
    }

    @Test
    fun `고객이 결제 중에 줄 수량을 줄여도 승인 뒤 장바구니 수량이 음수가 되지 않고 빈 줄은 지워진다`() {
        val (_, redMedium, blueMedium) = redAndBlue()
        addToCart(userId = 1, skuId = redMedium, quantity = 3)
        addToCart(userId = 1, skuId = blueMedium, quantity = 1)
        val orderId = placeWholeCart(1)
        changeCartItemQuantityService(
            ChangeCartItemQuantityCommand(
                userId = 1,
                skuId = redMedium,
                quantity = 1,
            ),
        )

        pay(orderId = orderId, userId = 1).code shouldBe "PAID"

        getCartService(CartQuery(userId = 1)) shouldBe emptyList()
    }

    @Test
    fun `같은 SKU에 재고보다 많은 주문이 동시에 몰려도 초과 판매가 없다`() {
        val (_, redMedium, _) = redAndBlue(availableQuantity = 5)
        (1L..20L).forEach { userId -> addToCart(userId = userId, skuId = redMedium, quantity = 1) }

        val results = concurrently(20) { index ->
            runCatching { placeWholeCart(index + 1L) }
        }

        results.count { result -> result.isSuccess } shouldBe 5
        results.mapNotNull { result -> result.exceptionOrNull() }.forEach { failure ->
            failure.javaClass shouldBe OutOfStockException::class.java
        }
        skuStock(redMedium) shouldBe 0
        orderDatabase
            .sql("SELECT COUNT(*) FROM order_item_units WHERE sku_id = ?")
            .param(redMedium)
            .query(Int::class.java)
            .single() shouldBe 5
    }
}
