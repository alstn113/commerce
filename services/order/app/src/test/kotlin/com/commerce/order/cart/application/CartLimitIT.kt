package com.commerce.order.cart.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.cart.application.dto.CartQuery
import com.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand
import com.commerce.order.cart.application.dto.RemoveCartItemCommand
import com.commerce.order.cart.application.exception.CartLimitExceededException
import com.commerce.order.cart.domain.CartLimits
import com.commerce.order.cart.domain.CartUnavailableReason
import com.commerce.order.ordering.application.dto.OrderQuery
import com.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.commerce.order.product.application.dto.ChangeProductCommand
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.DeleteSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.application.exception.SkuNotFoundException
import com.commerce.order.product.application.exception.SkuUnavailableException
import com.commerce.order.product.domain.ProductStatus
import com.commerce.order.product.domain.SkuStatus
import com.commerce.support.concurrently
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CartLimitIT : OrderIntegrationTest() {
    private fun manySkus(count: Int, stock: Int = 1_000): List<Long> {
        return productWithSkus(
            skus = (1..count).map { index ->
                NewSku(price = 1_000, stock = stock, firstOptionValue = "옵션$index")
            },
            optionNames = listOf("옵션"),
        ).skuIds
    }

    private fun add(skuId: Long, quantity: Int, userId: Long = 1) {
        addCartItemService(
            AddCartItemCommand(
                userId = userId,
                skuId = skuId,
                quantity = quantity,
            ),
        )
    }

    private fun set(skuId: Long, quantity: Int, userId: Long = 1) {
        changeCartItemQuantityService(
            ChangeCartItemQuantityCommand(
                userId = userId,
                skuId = skuId,
                quantity = quantity,
            ),
        )
    }

    private fun cart(userId: Long = 1): Map<Long, Int> {
        return getCartService(CartQuery(userId = userId)).associate { line -> line.skuId to line.quantity }
    }

    @Test
    fun `줄은 50개까지 담고 51번째 줄은 거절하며 이미 담은 줄의 수량은 올릴 수 있다`() {
        val skuIds = manySkus(CartLimits.MAX_LINES + 1)
        skuIds.take(CartLimits.MAX_LINES).forEach { skuId -> add(skuId, 1) }

        shouldThrow<CartLimitExceededException> { add(skuIds.last(), 1) }
        add(skuIds.first(), 1)

        cart().size shouldBe CartLimits.MAX_LINES
        cart().getValue(skuIds.first()) shouldBe 2
    }

    @Test
    fun `줄당 수량은 100개까지이고 누적해서 넘기려 해도 거절한다`() {
        val (first, second) = manySkus(2)
        add(first, 60)

        shouldThrow<CartLimitExceededException> { add(first, 41) }
        shouldThrow<CartLimitExceededException> { add(second, CartLimits.MAX_QUANTITY_PER_LINE + 1) }
        add(first, 40)

        cart() shouldBe mapOf(first to 100)
    }

    @Test
    fun `주문 전체 수량은 300개까지이고 PUT도 바꾼 뒤의 값으로 검사한다`() {
        val skuIds = manySkus(4)
        skuIds.take(3).forEach { skuId -> add(skuId, CartLimits.MAX_QUANTITY_PER_LINE) }

        shouldThrow<CartLimitExceededException> { add(skuIds[3], 1) }
        set(skuIds[0], 50)
        add(skuIds[3], 50)
        shouldThrow<CartLimitExceededException> { set(skuIds[0], 51) }
        shouldThrow<CartLimitExceededException> { set(skuIds[0], CartLimits.MAX_QUANTITY_PER_LINE + 1) }

        cart().values.sum() shouldBe CartLimits.MAX_TOTAL_QUANTITY
    }

    @Test
    fun `서로 다른 SKU를 49줄 위에 동시에 담아도 50줄을 넘지 않는다`() {
        val skuIds = manySkus(CartLimits.MAX_LINES + 4)
        skuIds.take(CartLimits.MAX_LINES - 1).forEach { skuId -> add(skuId, 1) }
        val extra = skuIds.drop(CartLimits.MAX_LINES - 1)

        val results = concurrently(extra.size) { index -> runCatching { add(extra[index], 1) } }

        results.count { result -> result.isSuccess } shouldBe 1
        results.filter { result -> result.isFailure }.forEach { result ->
            result.exceptionOrNull()!!.javaClass shouldBe CartLimitExceededException::class.java
        }
        cart().size shouldBe CartLimits.MAX_LINES
    }

    @Test
    fun `각각은 300개 안이지만 합치면 넘는 두 PUT이 동시에 오면 하나만 성공한다`() {
        val (first, second, third, fourth) = manySkus(4)
        add(first, 100)
        add(second, 100)
        add(third, 40)
        add(fourth, 40)

        val results = concurrently(2) { index -> runCatching { set(if (index == 0) third else fourth, 60) } }

        results.count { result -> result.isSuccess } shouldBe 1
        cart().values.sum() shouldBe CartLimits.MAX_TOTAL_QUANTITY
    }

    @Test
    fun `서로 다른 사용자의 장바구니 한도는 서로 막지 않는다`() {
        val skuIds = manySkus(CartLimits.MAX_LINES)

        val results = concurrently(4) { index ->
            skuIds.forEach { skuId -> add(skuId, 1, userId = 10L + index) }
        }

        results.size shouldBe 4
        (10L..13L).forEach { userId -> cart(userId).size shouldBe CartLimits.MAX_LINES }
    }

    @Test
    fun `없는 SKU는 404이고 판매 불가 SKU는 담거나 수량을 올릴 수 없지만 지우는 것은 언제나 된다`() {
        val (productId, suspended, deleted, alive) = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, stock = 5, firstOptionValue = "중지"),
                NewSku(price = 1_000, stock = 5, firstOptionValue = "삭제"),
                NewSku(price = 1_000, stock = 5, firstOptionValue = "정상"),
            ),
            optionNames = listOf("옵션"),
        ).let { created -> listOf(created.productId) + created.skuIds }
        add(suspended, 1)
        add(deleted, 1)
        add(alive, 1)
        changeSkuService(ChangeSkuCommand(productId = productId, skuId = suspended, status = SkuStatus.SUSPENDED))
        deleteSkuService(DeleteSkuCommand(productId = productId, skuId = deleted))

        shouldThrow<SkuNotFoundException> { add(987_654, 1) }
        shouldThrow<SkuUnavailableException> { add(suspended, 1) }
        shouldThrow<SkuUnavailableException> { add(deleted, 1) }
        shouldThrow<SkuUnavailableException> { set(suspended, 3) }
        set(suspended, 0)
        removeCartItemService(RemoveCartItemCommand(userId = 1, skuId = deleted))

        cart() shouldBe mapOf(alive to 1)
    }

    @Test
    fun `장바구니 줄은 판매 불가 사유와 함께 남고 사유는 상품·SKU·재고 순으로 알려 준다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, stock = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, stock = 1, firstOptionValue = "부족"),
                NewSku(price = 1_000, stock = 5, firstOptionValue = "중지"),
                NewSku(price = 1_000, stock = 5, firstOptionValue = "삭제"),
            ),
            optionNames = listOf("옵션"),
        )
        val (fine, short, suspended, deleted) = created.skuIds
        created.skuIds.forEach { skuId -> add(skuId, 2) }
        changeSkuService(
            ChangeSkuCommand(productId = created.productId, skuId = suspended, status = SkuStatus.SUSPENDED),
        )
        deleteSkuService(DeleteSkuCommand(productId = created.productId, skuId = deleted))

        val reasons = getCartService(CartQuery(userId = 1)).associate { line -> line.skuId to line.unavailableReason }

        reasons shouldBe mapOf(
            fine to null,
            short to CartUnavailableReason.OUT_OF_STOCK,
            suspended to CartUnavailableReason.SKU_SUSPENDED,
            deleted to CartUnavailableReason.SKU_DELETED,
        )
        changeProductService(ChangeProductCommand(productId = created.productId, status = ProductStatus.SUSPENDED))
        getCartService(CartQuery(userId = 1)).map { line -> line.unavailableReason }.distinct() shouldBe
            listOf(CartUnavailableReason.PRODUCT_SUSPENDED)
        getCartService(CartQuery(userId = 1)).any { line -> line.purchasable } shouldBe false
    }

    @Test
    fun `주문 생성은 잠근 줄 가운데 고른 줄을 다시 검사해 한도를 넘으면 SKU 잠금 전에 거절한다`() {
        val skuIds = manySkus(CartLimits.MAX_LINES + 1, stock = 10)
        skuIds.forEach { skuId ->
            orderDatabase
                .sql("INSERT INTO cart_items (user_id, sku_id, quantity) VALUES (1, ?, 1)")
                .param(skuId)
                .update()
        }

        shouldThrow<CartLimitExceededException> { placeWholeCart(1) }

        skuIds.forEach { skuId -> skuStock(skuId) shouldBe 10 }
        orderDatabase.sql("SELECT COUNT(*) FROM orders").query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `장바구니 전체가 한도를 넘어도 고른 줄이 한도 안이면 주문하고 나머지는 장바구니에 남는다`() {
        val skuIds = manySkus(CartLimits.MAX_LINES + 1, stock = 10)
        skuIds.forEach { skuId ->
            orderDatabase
                .sql("INSERT INTO cart_items (user_id, sku_id, quantity) VALUES (1, ?, 1)")
                .param(skuId)
                .update()
        }

        val orderId = placeOrderService(PlaceOrderCommand(userId = 1, skuIds = skuIds.take(2).toSet()))

        getOrderService(OrderQuery(orderId = orderId)).items.map { item -> item.skuId } shouldBe skuIds.take(2)
        cart().size shouldBe CartLimits.MAX_LINES + 1
    }
}
