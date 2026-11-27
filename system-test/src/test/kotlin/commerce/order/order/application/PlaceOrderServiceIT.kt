package commerce.order.order.application

import commerce.order.cancel.application.*
import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cancel.domain.*
import commerce.order.cart.application.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.common.presentation.api.exception.errorTypeOf
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.order.domain.*
import commerce.order.outbox.application.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.outbox.domain.*
import commerce.order.outbox.infra.coupon.*
import commerce.order.outbox.infra.coupon.dto.*
import commerce.order.payment.application.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.*
import commerce.order.payment.infra.toss.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.payment.infra.toss.dto.*
import commerce.order.product.application.*
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import commerce.order.reconciliation.domain.*
import commerce.system.support.*
import commerce.system.support.FaultyCouponHttp.Mode
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.sql.DriverManager
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 장바구니 → 주문: 가격 스냅샷과 선착순 재고(조건부 차감). */
class PlaceOrderServiceIT : AbstractIntegrationTest() {

    @Test
    fun `주문 시점의 상품 가격으로 스냅샷한다`() {
        val p = product(10_000)
        addCartItem(1, p, 1)
        addCartItem(1, p, 2) // 담기 = 더하기
        getCart(1).single().quantity shouldBe 3
        changeCartItemQuantity(1, p, 2)
        changeProductPrice(p, 12_000) // 담은 뒤 가격 인상

        val orderId = placeOrder(1)

        getOrder(orderId).totalAmount shouldBe 24_000L
        getCart(1).single().quantity shouldBe 2 // 주문만으로는 장바구니를 비우지 않음
    }

    @Test
    fun `수량을 0으로 바꾸면 담은 상품을 지우고 빈 장바구니는 주문을 거부한다`() {
        val p = product(1_000)
        addCartItem(1, p, 1)
        changeCartItemQuantity(1, p, 0)
        shouldThrow<CartEmptyException> { placeOrder(1) }
    }

    @Test
    fun `재고 1개에 10명이 동시에 주문하면 1명만 성공한다`() {
        val p = product(1_000, stock = 1)
        (1L..10L).forEach { addCartItem(it, p, 1) }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(10)
        val results = (1L..10L).map { u ->
            pool.submit<String> {
                start.await()
                runCatching { placeOrder(u) }.fold({ "OK" }, { errorTypeOf(it as BaseException).code })
            }
        }
        start.countDown()
        results.map { it.get() } shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "OUT_OF_STOCK" }
        db.sql("SELECT stock FROM products WHERE id = ?").param(p).query(Int::class.java).single() shouldBe 0
    }

    @Test
    fun `상품 하나라도 재고가 모자라면 주문 전체를 롤백한다`() {
        val a = product(1_000, stock = 5)
        val b = product(2_000, stock = 0)
        addCartItem(1, a, 1)
        addCartItem(1, b, 1)
        shouldThrow<OutOfStockException> { placeOrder(1) }
        db.sql("SELECT stock FROM products WHERE id = ?").param(a).query(Int::class.java).single() shouldBe 5
    }

    @Test
    fun `결제가 끝나면 산 수량만 장바구니에서 빼고 결제 전에 만료되면 장바구니는 그대로다`() {
        val p = product(10_000)
        val q = product(5_000)
        addCartItem(1, p, 3)
        addCartItem(1, q, 1)
        val o = placeOrder(1)
        addCartItem(1, p, 1) // 결제 중에 하나 더 담음
        pay(o, 1).code shouldBe "PAID"
        getCart(1).map { it.productId to it.quantity } shouldBe listOf(p to 1) // 산 3개·1개만 빠짐

        val o2 = placeOrder(1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrders()
        orderStatus(o2) shouldBe "EXPIRED"
        getCart(1).map { it.productId to it.quantity } shouldBe listOf(p to 1)
    }

    @Test
    fun `다시 주문하면 이전 결제 대기 주문을 만료해 재고를 바로 푼다`() {
        val p = product(10_000, stock = 3)
        addCartItem(1, p, 2)
        val first = placeOrder(1)
        stock(p) shouldBe 1
        val second = placeOrder(1) // 같은 장바구니로 "주문하기"를 다시 누름
        orderStatus(first) shouldBe "EXPIRED"
        orderStatus(second) shouldBe "PENDING"
        stock(p) shouldBe 1 // 앞 주문의 2개가 풀리고 새 주문이 2개를 잡음
    }

    @Test
    fun `결제 중인 주문은 새 주문이 대체하지 않는다`() {
        val p = product(10_000)
        addCartItem(1, p, 1)
        val first = placeOrder(1)
        pg.inject(Fault.TIMEOUT_AFTER_APPROVE)
        pay(first, 1).code shouldBe "PAYMENT_UNKNOWN" // PAYING에 머묾
        placeOrder(1)
        orderStatus(first) shouldBe "PAYING"
    }

    @Test
    fun `같은 사용자가 주문하기를 동시에 여러 번 눌러도 결제 대기 주문은 하나이고 재고도 한 번만 잡힌다`() {
        val p = product(10_000, stock = 10)
        addCartItem(1, p, 2)
        concurrently(5) { placeOrder(1) }
        db.sql("SELECT COUNT(*) FROM orders WHERE user_id = 1 AND status = 'PENDING'").query(Int::class.java).single() shouldBe 1
        stock(p) shouldBe 8
    }

    @Test
    fun `다시 주문하는 사용자와 새로 주문하는 사용자가 상품을 엇갈려 잡아도 교착 없이 끝난다`() {
        val p1 = product(1_000, stock = 10_000)
        val p2 = product(1_000, stock = 10_000)
        val pool = Executors.newFixedThreadPool(16)
        repeat(20) { round ->
            val pairs = (0 until 8).map { 1_000L + (round * 8 + it) * 2 }
            pairs.forEach { a ->
                addCartItem(a, p2, 1); placeOrder(a) // A의 이전 결제 대기 주문은 P2
                db.sql("DELETE FROM cart_items WHERE user_id = ?").param(a).update()
                addCartItem(a, p1, 1) // A의 새 장바구니는 P1: 반환은 P2, 차감은 P1
                addCartItem(a + 1, p1, 1); addCartItem(a + 1, p2, 1) // B는 P1 → P2
            }
            val start = CountDownLatch(1)
            val jobs = pairs.flatMap { listOf(it, it + 1) }.map { u -> pool.submit<String?> { start.await(); runCatching { placeOrder(u) }.exceptionOrNull()?.toString() } }
            start.countDown()
            jobs.mapNotNull { it.get() } shouldBe emptyList()
        }
        pool.shutdown()
    }
}
