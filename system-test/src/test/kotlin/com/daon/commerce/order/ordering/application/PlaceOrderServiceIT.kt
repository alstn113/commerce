package com.daon.commerce.order.ordering.application

import com.daon.commerce.order.cart.application.dto.AddCartItemCommand
import com.daon.commerce.order.cart.application.dto.CartQuery
import com.daon.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand
import com.daon.commerce.order.common.application.exception.BaseException
import com.daon.commerce.order.common.presentation.api.exception.errorTypeOf
import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.ordering.application.dto.PlaceOrderCommand
import com.daon.commerce.order.ordering.application.exception.CartEmptyException
import com.daon.commerce.order.ordering.application.exception.OutOfStockException
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.application.dto.ChangeSkuCommand
import com.daon.commerce.order.product.application.dto.DeleteSkuCommand
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.application.exception.SkuUnavailableException
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.FaultyTossPayments.Fault
import com.daon.commerce.system.support.TestClock
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PlaceOrderServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    @Autowired lateinit var transactionTemplate: TransactionTemplate

    @Test
    fun `주문 시점의 상품 가격으로 스냅샷한다`() {
        val productId = product(10_000)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        getCartService(CartQuery(userId = 1)).single().quantity shouldBe 3
        changeCartItemQuantityService(
            ChangeCartItemQuantityCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        changePrice(
            productId = productId,
            price = 12_000,
        )

        val orderId = placeOrderService(PlaceOrderCommand(userId = 1))

        getOrderService(OrderQuery(orderId = orderId)).totalAmount shouldBe 24_000L
        getCartService(CartQuery(userId = 1)).single().quantity shouldBe 2
    }

    @Test
    fun `수량을 0으로 바꾸면 담은 상품을 지우고 빈 장바구니는 주문을 거부한다`() {
        val productId = product(1_000)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        changeCartItemQuantityService(
            ChangeCartItemQuantityCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 0,
            ),
        )
        shouldThrow<CartEmptyException> {
            placeOrderService(PlaceOrderCommand(userId = 1))
        }
    }

    @Test
    fun `재고 1개에 10명이 동시에 주문하면 1명만 성공한다`() {
        val productId = product(1_000, stock = 1)
        (1L..10L).forEach { userId ->
            addCartItemService(
                AddCartItemCommand(
                    userId = userId,
                    skuId = skuOf(productId),
                    quantity = 1,
                ),
            )
        }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(10)
        val results = (1L..10L).map { userId ->
            pool.submit<String> {
                start.await()
                runCatching { placeOrderService(PlaceOrderCommand(userId = userId)) }.fold(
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
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(inStockProductId),
                quantity = 1,
            ),
        )
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(soldOutProductId),
                quantity = 1,
            ),
        )
        shouldThrow<OutOfStockException> {
            placeOrderService(PlaceOrderCommand(userId = 1))
        }
        stock(inStockProductId) shouldBe 5
    }

    @Test
    fun `결제가 끝나면 산 수량만 장바구니에서 빼고 결제 전에 만료되면 장바구니는 그대로다`() {
        val firstProductId = product(10_000)
        val secondProductId = product(5_000)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(firstProductId),
                quantity = 3,
            ),
        )
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(secondProductId),
                quantity = 1,
            ),
        )
        val paidOrderId = placeOrderService(PlaceOrderCommand(userId = 1))
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(firstProductId),
                quantity = 1,
            ),
        )
        pay(
            orderId = paidOrderId,
            userId = 1,
        ).code shouldBe "PAID"
        cartQuantities() shouldBe listOf(firstProductId to 1)

        val expiredOrderId = placeOrderService(PlaceOrderCommand(userId = 1))
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        orderStatus(expiredOrderId) shouldBe "EXPIRED"
        cartQuantities() shouldBe listOf(firstProductId to 1)
    }

    @Test
    fun `다시 주문하면 이전 결제 대기 주문을 만료해 재고를 바로 푼다`() {
        val productId = product(10_000, stock = 3)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        val first = placeOrderService(PlaceOrderCommand(userId = 1))
        stock(productId) shouldBe 1
        val second = placeOrderService(PlaceOrderCommand(userId = 1))
        orderStatus(first) shouldBe "EXPIRED"
        orderStatus(second) shouldBe "PENDING"
        stock(productId) shouldBe 1
    }

    @Test
    fun `결제 중인 주문은 새 주문이 대체하지 않는다`() {
        val productId = product(10_000)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        val first = placeOrderService(PlaceOrderCommand(userId = 1))
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        pay(
            orderId = first,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        placeOrderService(PlaceOrderCommand(userId = 1))
        orderStatus(first) shouldBe "PAYING"
    }

    @Test
    fun `같은 사용자가 주문하기를 동시에 여러 번 눌러도 결제 대기 주문은 하나이고 재고도 한 번만 잡힌다`() {
        val productId = product(10_000, stock = 10)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        concurrently(5) { placeOrderService(PlaceOrderCommand(userId = 1)) }
        orderDatabase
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
                addCartItemService(
                    AddCartItemCommand(
                        userId = reorderingUserId,
                        skuId = skuOf(secondProductId),
                        quantity = 1,
                    ),
                )
                placeOrderService(PlaceOrderCommand(userId = reorderingUserId))
                orderDatabase.sql("DELETE FROM cart_items WHERE user_id = ?").param(reorderingUserId).update()
                addCartItemService(
                    AddCartItemCommand(
                        userId = reorderingUserId,
                        skuId = skuOf(firstProductId),
                        quantity = 1,
                    ),
                )
                addCartItemService(
                    AddCartItemCommand(
                        userId = reorderingUserId + 1,
                        skuId = skuOf(firstProductId),
                        quantity = 1,
                    ),
                )
                addCartItemService(
                    AddCartItemCommand(
                        userId = reorderingUserId + 1,
                        skuId = skuOf(secondProductId),
                        quantity = 1,
                    ),
                )
            }
            val start = CountDownLatch(1)
            val jobs = reorderingUserIds
                .flatMap { reorderingUserId -> listOf(reorderingUserId, reorderingUserId + 1) }
                .map { userId ->
                    pool.submit<String?> {
                        start.await()
                        runCatching {
                            placeOrderService(PlaceOrderCommand(userId = userId))
                        }.exceptionOrNull()?.toString()
                    }
                }
            start.countDown()
            jobs.mapNotNull { job -> job.get() } shouldBe emptyList()
        }
        pool.shutdown()
    }

    @Test
    fun `다른 사용자의 주문이 결제를 시작하는 동안 새 주문을 해도 교착 없이 끝난다`() {
        val productId = product(10_000)
        val payingOrderId = orderOf(1, productId to 1)
        addCartItemService(
            AddCartItemCommand(
                userId = 2,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        val locked = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val paying = pool.submit<Boolean> {
            transactionTemplate.execute {
                orderRepository.lock(
                    orderId = payingOrderId,
                    userId = 1,
                )
                locked.countDown()
                proceed.await()
                orderRepository.startPaying(
                    orderId = payingOrderId,
                    attemptId = "paying-attempt",
                    discount = 0,
                    now = TestClock.instant(),
                )
            }
        }
        locked.await()
        val placing = pool.submit<Long> { placeOrderService(PlaceOrderCommand(userId = 2)) }
        eventually(10_000) { (placing.isDone || lockWaiters("orders") > 0) shouldBe true }
        proceed.countDown()

        val placingFailure = runCatching { placing.get(30, TimeUnit.SECONDS) }.exceptionOrNull()?.toString()
        val payingFailure = runCatching { paying.get(30, TimeUnit.SECONDS) }.exceptionOrNull()?.toString()
        pool.shutdown()
        listOfNotNull(placingFailure, payingFailure) shouldBe emptyList()
        orderStatus(payingOrderId) shouldBe "PAYING"
    }

    @Test
    fun `같은 사용자의 주문이 결제를 시작하는 동안 새 주문을 해도 교착 없이 끝나고 결제 중인 주문은 대체하지 않는다`() {
        val productId = product(10_000)
        val payingOrderId = orderOf(1, productId to 1)
        val locked = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val paying = pool.submit<Boolean> {
            transactionTemplate.execute {
                orderRepository.lock(
                    orderId = payingOrderId,
                    userId = 1,
                )
                locked.countDown()
                proceed.await(30, TimeUnit.SECONDS)
                orderRepository.startPaying(
                    orderId = payingOrderId,
                    attemptId = "paying-attempt",
                    discount = 0,
                    now = TestClock.instant(),
                )
            }
        }
        locked.await()
        val placing = pool.submit<Long> { placeOrderService(PlaceOrderCommand(userId = 1)) }
        val placedOrderId = try {
            eventually(10_000) { (placing.isDone || lockWaiters("orders") > 0) shouldBe true }
            proceed.countDown()
            val placingFailure = runCatching { placing.get(30, TimeUnit.SECONDS) }.exceptionOrNull()?.toString()
            val payingFailure = runCatching { paying.get(30, TimeUnit.SECONDS) }.exceptionOrNull()?.toString()
            listOfNotNull(placingFailure, payingFailure) shouldBe emptyList()
            placing.get()
        } finally {
            proceed.countDown()
            pool.shutdownNow()
        }

        orderStatus(payingOrderId) shouldBe "PAYING"
        orderStatus(placedOrderId) shouldBe "PENDING"
        stock(productId) shouldBe 98
    }

    @Test
    fun `판매중지된 상품은 주문할 수 없고 재고는 그대로다`() {
        val productId = product(10_000, stock = 5)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                status = ProductStatus.SUSPENDED,
            ),
        )

        shouldThrow<SkuUnavailableException> { placeOrderService(PlaceOrderCommand(userId = 1)) }

        stock(productId) shouldBe 5
    }

    @Test
    fun `삭제된 상품은 주문할 수 없다`() {
        val productId = product(10_000)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                status = ProductStatus.DELETED,
            ),
        )

        shouldThrow<SkuUnavailableException> { placeOrderService(PlaceOrderCommand(userId = 1)) }
    }

    @Test
    fun `판매가 다시 열린 상품은 다시 주문할 수 있다`() {
        val productId = product(10_000)
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                status = ProductStatus.SUSPENDED,
            ),
        )
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                status = ProductStatus.ON_SALE,
            ),
        )

        orderOf(1, productId to 1)

        stock(productId) shouldBe 99
    }

    @Test
    fun `이미 예약된 주문은 그 뒤에 판매중지해도 승인 시점에 판매 상태를 다시 확인하지 않고 결제된다`() {
        val productId = product(10_000)
        val orderId = orderOf(1, productId to 1)
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                status = ProductStatus.SUSPENDED,
            ),
        )

        pay(
            orderId = orderId,
            userId = 1,
        ).code shouldBe "PAID"
    }

    @Test
    fun `주문 가격은 상품 잠금을 잡은 뒤 읽으므로 잠금을 기다리는 동안 커밋된 가격 변경을 따른다`() {
        val productId = product(10_000)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        val changing = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val changed = pool.submit<Unit> {
            transactionTemplate.execute {
                changePrice(
                    productId = productId,
                    price = 15_000,
                )
                changing.countDown()
                commit.await()
            }
        }
        changing.await()
        val placing = pool.submit<Long> { placeOrderService(PlaceOrderCommand(userId = 1)) }
        eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
        commit.countDown()

        changed.get(30, TimeUnit.SECONDS)
        val orderId = placing.get(30, TimeUnit.SECONDS)
        pool.shutdown()

        getOrderService(OrderQuery(orderId = orderId)).totalAmount shouldBe 30_000L
    }

    @Test
    fun `관리자가 이름과 가격을 함께 바꾸면 품목 이름과 대표 이름과 가격이 모두 새 값이다`() {
        val productId = product(price = 10_000, name = "옛 이름")
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        val changing = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val changed = pool.submit<Unit> {
            transactionTemplate.execute {
                changeProductService(ChangeProductCommand(productId = productId, name = "새 이름"))
                changePrice(
                    productId = productId,
                    price = 15_000,
                )
                changing.countDown()
                commit.await(30, TimeUnit.SECONDS)
            }
        }
        changing.await()
        val placing = pool.submit<Long> { placeOrderService(PlaceOrderCommand(userId = 1)) }
        val orderId = try {
            eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
            commit.countDown()
            changed.get(30, TimeUnit.SECONDS)
            placing.get(30, TimeUnit.SECONDS)
        } finally {
            commit.countDown()
            pool.shutdownNow()
        }

        val order = getOrderService(OrderQuery(orderId = orderId))
        order.totalAmount shouldBe 30_000L
        order.items.single().productName shouldBe "새 이름"
        order.items.single().unitPrice shouldBe 15_000L
        listedOrder(orderId).representativeName shouldBe "새 이름"
    }

    @Test
    fun `대체 주문도 주문 시점의 이름을 새로 확정하고 옛 주문의 이름은 그대로다`() {
        val productId = product(price = 10_000, name = "처음 이름")
        val firstOrderId = orderOf(1, productId to 1)
        changeProductService(
            ChangeProductCommand(
                productId = productId,
                name = "바뀐 이름",
            ),
        )

        val secondOrderId = orderOf(1, productId to 1)

        orderStatus(firstOrderId) shouldBe "EXPIRED"
        getOrderService(OrderQuery(orderId = firstOrderId)).items.single().productName shouldBe "처음 이름"
        getOrderService(OrderQuery(orderId = secondOrderId)).items.single().productName shouldBe "바뀐 이름"
        listedOrder(firstOrderId).representativeName shouldBe "처음 이름"
        listedOrder(secondOrderId).representativeName shouldBe "바뀐 이름"
    }

    @Test
    fun `상품 잠금을 기다리는 사이 판매중지되면 새 주문도 기존 주문의 대체도 함께 롤백된다`() {
        val productId = product(price = 10_000, stock = 5)
        val firstOrderId = orderOf(1, productId to 1)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 1,
            ),
        )
        val suspending = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val suspended = pool.submit<Unit> {
            transactionTemplate.execute {
                changeProductService(
                    ChangeProductCommand(
                        productId = productId,
                        status = ProductStatus.SUSPENDED,
                    ),
                )
                suspending.countDown()
                commit.await(30, TimeUnit.SECONDS)
            }
        }
        suspending.await()
        val placing = pool.submit<Long> { placeOrderService(PlaceOrderCommand(userId = 1)) }
        val placingFailure = try {
            eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
            commit.countDown()
            suspended.get(30, TimeUnit.SECONDS)
            runCatching { placing.get(30, TimeUnit.SECONDS) }.exceptionOrNull()
        } finally {
            commit.countDown()
            pool.shutdownNow()
        }

        placingFailure?.cause?.javaClass shouldBe SkuUnavailableException::class.java
        orderStatus(firstOrderId) shouldBe "PENDING"
        orderPage(userId = 1).items.map { item -> item.orderId } shouldBe listOf(firstOrderId)
        stock(productId) shouldBe 4
    }

    @Test
    fun `줄 하나라도 판매 불가면 주문 전체를 거절하고 다른 줄의 재고도 그대로이며 판매 불가가 재고 부족보다 먼저다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, stock = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, stock = 5, firstOptionValue = "중지"),
                NewSku(price = 1_000, stock = 0, firstOptionValue = "품절"),
            ),
            optionNames = listOf("옵션"),
        )
        val (fine, suspended, soldOut) = created.skuIds
        listOf(fine, suspended).forEach { skuId ->
            addCartItemService(AddCartItemCommand(userId = 1, skuId = skuId, quantity = 1))
        }
        changeSkuService(
            ChangeSkuCommand(productId = created.productId, skuId = suspended, status = SkuStatus.SUSPENDED),
        )

        shouldThrow<SkuUnavailableException> { placeOrderService(PlaceOrderCommand(userId = 1)) }

        skuStock(fine) shouldBe 5
        skuStock(suspended) shouldBe 5
        orderDatabase.sql("SELECT COUNT(*) FROM orders").query(Int::class.java).single() shouldBe 0
        orderDatabase.sql("DELETE FROM cart_items WHERE user_id = 1 AND sku_id = ?").param(suspended).update()
        orderDatabase.sql("INSERT INTO cart_items (user_id, sku_id, quantity) VALUES (1, ?, 1)").param(soldOut).update()
        shouldThrow<OutOfStockException> { placeOrderService(PlaceOrderCommand(userId = 1)) }
        deleteSkuService(DeleteSkuCommand(productId = created.productId, skuId = soldOut))
        shouldThrow<SkuUnavailableException> { placeOrderService(PlaceOrderCommand(userId = 1)) }
        skuStock(fine) shouldBe 5
    }

    @Test
    fun `승인 거절로 PENDING이 여러 건이 돼도 다음 주문이 모두 대체하고 주문마다 자기 SKU 재고를 돌려준다`() {
        val created = productWithSkus(
            skus = listOf("a", "b", "c").map { value -> NewSku(price = 1_000, stock = 10, firstOptionValue = value) },
            optionNames = listOf("옵션"),
        )
        val (skuA, skuB, skuC) = created.skuIds
        fun cartOnly(vararg lines: Pair<Long, Int>) {
            orderDatabase.sql("DELETE FROM cart_items WHERE user_id = 1").update()
            lines.forEach { (skuId, quantity) ->
                addCartItemService(AddCartItemCommand(userId = 1, skuId = skuId, quantity = quantity))
            }
        }
        fun payingThenPending(orderId: Long, attemptId: String) {
            transactionTemplate.execute {
                orderRepository.startPaying(
                    orderId = orderId,
                    attemptId = attemptId,
                    discount = 0,
                    now = TestClock.instant(),
                )
            } shouldBe true
        }
        fun returnToPending(orderId: Long, attemptId: String) {
            transactionTemplate.execute {
                orderRepository.revertToPending(orderId = orderId, attemptId = attemptId)
            } shouldBe true
        }
        cartOnly(skuA to 2)
        val first = placeOrderService(PlaceOrderCommand(userId = 1))
        payingThenPending(first, "attempt-1")
        cartOnly(skuB to 3)
        val second = placeOrderService(PlaceOrderCommand(userId = 1))
        payingThenPending(second, "attempt-2")
        cartOnly(skuC to 4)
        val third = placeOrderService(PlaceOrderCommand(userId = 1))
        returnToPending(first, "attempt-1")
        returnToPending(second, "attempt-2")
        listOf(first, second, third).map { orderId -> orderStatus(orderId) } shouldBe List(3) { "PENDING" }
        listOf(skuA, skuB, skuC).map { skuId -> skuStock(skuId) } shouldBe listOf(8, 7, 6)
        cartOnly(skuA to 1, skuC to 1)

        val fourth = placeOrderService(PlaceOrderCommand(userId = 1))

        listOf(first, second, third).map { orderId -> orderStatus(orderId) } shouldBe List(3) { "EXPIRED" }
        orderStatus(fourth) shouldBe "PENDING"
        listOf(skuA, skuB, skuC).map { skuId -> skuStock(skuId) } shouldBe listOf(9, 10, 9)
    }

    private fun cartQuantities(): List<Pair<Long, Int>> {
        return getCartService(CartQuery(userId = 1)).map { line -> line.productId to line.quantity }
    }
}
