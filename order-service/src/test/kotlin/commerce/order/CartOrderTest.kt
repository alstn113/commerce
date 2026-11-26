package commerce.order

import commerce.order.application.*
import commerce.order.domain.*
import commerce.order.infra.coupon.*
import commerce.order.infra.toss.*
import commerce.order.presentation.*
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class CartOrderTest : IntegrationTest() {

    @Test
    fun `장바구니는 가격을 저장하지 않는다 - 주문 시점 가격으로 스냅샷`() {
        val p = product(10_000)
        addCartItem(1, p, 1)
        addCartItem(1, p, 2) // 담기 = 더하기
        getCart(1).single().quantity shouldBe 3
        changeCartItemQuantity(1, p, 2)
        changeProductPrice(p, 12_000) // 담은 뒤 가격 인상

        val orderId = placeOrder(1)

        getOrder(orderId)["totalAmount"] shouldBe 24_000L
        getCart(1) shouldBe emptyList()
    }

    @Test
    fun `수량 0으로 바꾸면 삭제, 빈 장바구니는 주문 불가`() {
        val p = product(1_000)
        addCartItem(1, p, 1)
        changeCartItemQuantity(1, p, 0)
        shouldThrow<ApiException> { placeOrder(1) }.code shouldBe "CART_EMPTY"
    }

    @Test
    fun `선착순 재고 - 재고 1개에 10명이 동시에 주문하면 1명만 성공`() {
        val p = product(1_000, stock = 1)
        (1L..10L).forEach { addCartItem(it, p, 1) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(10)
        val results = (1L..10L).map { u ->
            pool.submit<String> {
                start.await()
                runCatching { placeOrder(u) }.fold({ "OK" }, { (it as ApiException).code })
            }
        }
        start.countDown()
        results.map { it.get() } shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "OUT_OF_STOCK" }
        db.sql("SELECT stock FROM products WHERE id = ?").param(p).query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `여러 상품 중 하나라도 재고가 모자라면 전체 롤백`() {
        val a = product(1_000, stock = 5)
        val b = product(2_000, stock = 0)
        addCartItem(1, a, 1)
        addCartItem(1, b, 1)
        shouldThrow<ApiException> { placeOrder(1) }.code shouldBe "OUT_OF_STOCK"
        db.sql("SELECT stock FROM products WHERE id = ?").param(a).query(Int::class.java).single() shouldBe 5
    }
}
