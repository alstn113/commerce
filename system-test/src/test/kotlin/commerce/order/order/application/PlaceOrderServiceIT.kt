package commerce.order.order.application

import commerce.order.common.application.exception.BaseException
import commerce.order.common.presentation.api.exception.errorTypeOf
import commerce.order.order.application.exception.CartEmptyException
import commerce.order.order.application.exception.OutOfStockException
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class PlaceOrderServiceIT : AbstractIntegrationTest() {
    @Test
    fun `주문 시점의 상품 가격으로 스냅샷한다`() {
        val productId = product(10_000)
        addCartItem(
            userId = 1,
            productId = productId,
            quantity = 1,
        )
        addCartItem(
            userId = 1,
            productId = productId,
            quantity = 2,
        )
        getCart(1).single().quantity shouldBe 3
        changeCartItemQuantity(
            userId = 1,
            productId = productId,
            quantity = 2,
        )
        changeProductPrice(
            productId = productId,
            price = 12_000,
        )

        val orderId = placeOrder(1)

        getOrder(orderId).totalAmount shouldBe 24_000L
        getCart(1).single().quantity shouldBe 2
    }

    @Test
    fun `수량을 0으로 바꾸면 담은 상품을 지우고 빈 장바구니는 주문을 거부한다`() {
        val productId = product(1_000)
        addCartItem(
            userId = 1,
            productId = productId,
            quantity = 1,
        )
        changeCartItemQuantity(
            userId = 1,
            productId = productId,
            quantity = 0,
        )
        shouldThrow<CartEmptyException> {
            placeOrder(1)
        }
    }

    @Test
    fun `재고 1개에 10명이 동시에 주문하면 1명만 성공한다`() {
        val productId = product(1_000, stock = 1)
        (1L..10L).forEach { userId ->
            addCartItem(
                userId = userId,
                productId = productId,
                quantity = 1,
            )
        }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(10)
        val results = (1L..10L).map { userId ->
            pool.submit<String> {
                start.await()
                runCatching { placeOrder(userId) }.fold(
                    onSuccess = { "OK" },
                    onFailure = { exception -> errorTypeOf(exception as BaseException).code },
                )
            }
        }
        start.countDown()
        val codes = results.map { result -> result.get() }
        codes shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "OUT_OF_STOCK" }
        stock(productId) shouldBe 0
    }

    @Test
    fun `상품 하나라도 재고가 모자라면 주문 전체를 롤백한다`() {
        val inStockProductId = product(1_000, stock = 5)
        val soldOutProductId = product(2_000, stock = 0)
        addCartItem(
            userId = 1,
            productId = inStockProductId,
            quantity = 1,
        )
        addCartItem(
            userId = 1,
            productId = soldOutProductId,
            quantity = 1,
        )
        shouldThrow<OutOfStockException> {
            placeOrder(1)
        }
        stock(inStockProductId) shouldBe 5
    }

    @Test
    fun `결제가 끝나면 산 수량만 장바구니에서 빼고 결제 전에 만료되면 장바구니는 그대로다`() {
        val firstProductId = product(10_000)
        val secondProductId = product(5_000)
        addCartItem(
            userId = 1,
            productId = firstProductId,
            quantity = 3,
        )
        addCartItem(
            userId = 1,
            productId = secondProductId,
            quantity = 1,
        )
        val paidOrderId = placeOrder(1)
        addCartItem(
            userId = 1,
            productId = firstProductId,
            quantity = 1,
        )
        pay(
            orderId = paidOrderId,
            userId = 1,
        ).code shouldBe "PAID"
        cartQuantities() shouldBe listOf(firstProductId to 1)

        val expiredOrderId = placeOrder(1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        orderStatus(expiredOrderId) shouldBe "EXPIRED"
        cartQuantities() shouldBe listOf(firstProductId to 1)
    }

    @Test
    fun `다시 주문하면 이전 결제 대기 주문을 만료해 재고를 바로 푼다`() {
        val productId = product(10_000, stock = 3)
        addCartItem(
            userId = 1,
            productId = productId,
            quantity = 2,
        )
        val first = placeOrder(1)
        stock(productId) shouldBe 1
        val second = placeOrder(1)
        orderStatus(first) shouldBe "EXPIRED"
        orderStatus(second) shouldBe "PENDING"
        stock(productId) shouldBe 1
    }

    @Test
    fun `결제 중인 주문은 새 주문이 대체하지 않는다`() {
        val productId = product(10_000)
        addCartItem(
            userId = 1,
            productId = productId,
            quantity = 1,
        )
        val first = placeOrder(1)
        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)
        pay(
            orderId = first,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        placeOrder(1)
        orderStatus(first) shouldBe "PAYING"
    }

    @Test
    fun `같은 사용자가 주문하기를 동시에 여러 번 눌러도 결제 대기 주문은 하나이고 재고도 한 번만 잡힌다`() {
        val productId = product(10_000, stock = 10)
        addCartItem(
            userId = 1,
            productId = productId,
            quantity = 2,
        )
        concurrently(5) { placeOrder(1) }
        db
            .sql("SELECT COUNT(*) FROM orders WHERE user_id = 1 AND status = 'PENDING'")
            .query(Int::class.java)
            .single() shouldBe 1
        stock(productId) shouldBe 8
    }

    @Test
    fun `다시 주문하는 사용자와 새로 주문하는 사용자가 상품을 엇갈려 잡아도 교착 없이 끝난다`() {
        val firstProductId = product(1_000, stock = 10_000)
        val secondProductId = product(1_000, stock = 10_000)
        val pool = Executors.newFixedThreadPool(16)
        repeat(20) { round ->
            val reorderingUserIds = (0 until 8).map { index -> 1_000L + (round * 8 + index) * 2 }
            reorderingUserIds.forEach { reorderingUserId ->
                addCartItem(
                    userId = reorderingUserId,
                    productId = secondProductId,
                    quantity = 1,
                )
                placeOrder(reorderingUserId)
                db.sql("DELETE FROM cart_items WHERE user_id = ?").param(reorderingUserId).update()
                addCartItem(
                    userId = reorderingUserId,
                    productId = firstProductId,
                    quantity = 1,
                )
                addCartItem(
                    userId = reorderingUserId + 1,
                    productId = firstProductId,
                    quantity = 1,
                )
                addCartItem(
                    userId = reorderingUserId + 1,
                    productId = secondProductId,
                    quantity = 1,
                )
            }
            val start = CountDownLatch(1)
            val jobs = reorderingUserIds
                .flatMap { reorderingUserId -> listOf(reorderingUserId, reorderingUserId + 1) }
                .map { userId ->
                    pool.submit<String?> {
                        start.await()
                        runCatching { placeOrder(userId) }.exceptionOrNull()?.toString()
                    }
                }
            start.countDown()
            jobs.mapNotNull { job -> job.get() } shouldBe emptyList()
        }
        pool.shutdown()
    }

    private fun cartQuantities(): List<Pair<Long, Int>> {
        return getCart(1).map { line -> line.productId to line.quantity }
    }
}
