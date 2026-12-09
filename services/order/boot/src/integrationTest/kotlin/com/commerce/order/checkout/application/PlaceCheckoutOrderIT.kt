package com.commerce.order.checkout.application

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.cart.application.dto.CartQuery
import com.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand
import com.commerce.order.common.application.exception.BaseException
import com.commerce.order.common.presentation.api.exception.errorTypeOf
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.application.exception.CartEmptyException
import com.commerce.order.ordering.application.exception.OutOfStockException
import com.commerce.order.ordering.application.exception.PriceChangedException
import com.commerce.order.product.application.dto.ChangeProductCommand
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.DeleteSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.application.exception.SkuUnavailableException
import com.commerce.order.product.domain.ProductStatus
import com.commerce.order.product.domain.SkuStatus
import com.commerce.support.TestClock
import com.commerce.support.concurrently
import com.commerce.support.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class PlaceCheckoutOrderIT : OrderIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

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

        val orderId = placeWholeCart(1)

        orderResultOf(orderId).totalAmount shouldBe 24_000L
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
            placeWholeCart(1)
        }
    }

    @Test
    fun `재고 1개에 10명이 동시에 주문하면 1명만 성공한다`() {
        val productId = product(1_000, availableQuantity = 1)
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
                runCatching { placeWholeCart(userId) }.fold(
                    onSuccess = { "OK" },
                    onFailure = { exception -> checkNotNull(errorTypeOf(exception as BaseException)).code },
                )
            }
        }
        start.countDown()
        val codes = results.map { result -> result.get() }
        codes shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "OUT_OF_STOCK" }
        availableQuantity(productId) shouldBe 0
    }

    @Test
    fun `상품 하나라도 재고가 모자라면 주문 전체를 롤백한다`() {
        val inStockProductId = product(1_000, availableQuantity = 5)
        val soldOutProductId = product(2_000, availableQuantity = 0)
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
            placeWholeCart(1)
        }
        availableQuantity(inStockProductId) shouldBe 5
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
        val paidOrderId = placeWholeCart(1)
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

        val expiredOrderId = placeWholeCart(1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        orderStatus(expiredOrderId) shouldBe "EXPIRED"
        cartQuantities() shouldBe listOf(firstProductId to 1)
    }

    @Test
    fun `다시 주문하면 이전 결제 대기 주문을 만료해 재고를 바로 푼다`() {
        val productId = product(10_000, availableQuantity = 3)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        val first = placeWholeCart(1)
        availableQuantity(productId) shouldBe 1
        val second = placeWholeCart(1)
        orderStatus(first) shouldBe "EXPIRED"
        orderStatus(second) shouldBe "PENDING"
        availableQuantity(productId) shouldBe 1
    }

    @Test
    fun `고른 줄만 재고를 잡고 금액에 넣으며 고르지 않은 줄은 장바구니에 그대로 둔다`() {
        val red = skuOf(product(10_000, availableQuantity = 5))
        val blue = skuOf(product(3_000, availableQuantity = 5))
        addToCart(red, 2)
        addToCart(blue, 4)

        val orderId = placeOrder(userId = 1, skuIds = setOf(red))

        val order = orderResultOf(orderId)
        order.items.map { item -> item.skuId to item.quantity } shouldBe listOf(red to 2)
        order.totalAmount shouldBe 20_000L
        skuStock(red) shouldBe 3
        skuStock(blue) shouldBe 5
        getCartService(CartQuery(userId = 1))
            .map { line -> line.skuId to line.quantity }
            .shouldContainExactlyInAnyOrder(red to 2, blue to 4)
    }

    @Test
    fun `고르지 않은 줄이 판매 중지여도 고른 줄은 주문되고 고른 줄이 판매 중지이면 거절된다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "중지"),
            ),
            optionNames = listOf("옵션"),
        )
        val (fine, suspended) = created.skuIds
        addToCart(fine, 1)
        addToCart(suspended, 1)
        changeSkuService(
            ChangeSkuCommand(productId = created.productId, skuId = suspended, status = SkuStatus.SUSPENDED),
        )

        shouldThrow<SkuUnavailableException> {
            placeOrder(userId = 1, skuIds = setOf(fine, suspended))
        }
        skuStock(fine) shouldBe 5

        val orderId = placeOrder(userId = 1, skuIds = setOf(fine))

        orderResultOf(orderId).items.map { item -> item.skuId } shouldBe listOf(fine)
        skuStock(fine) shouldBe 4
    }

    @Test
    fun `다른 줄을 골라 다시 주문하면 이전 결제 대기 주문을 대체하고 그 재고를 돌려준다`() {
        val red = skuOf(product(10_000, availableQuantity = 3))
        val blue = skuOf(product(5_000, availableQuantity = 3))
        addToCart(red, 2)
        addToCart(blue, 1)
        val first = placeOrder(userId = 1, skuIds = setOf(red))
        skuStock(red) shouldBe 1

        val second = placeOrder(userId = 1, skuIds = setOf(blue))

        orderStatus(first) shouldBe "EXPIRED"
        orderStatus(second) shouldBe "PENDING"
        skuStock(red) shouldBe 3
        skuStock(blue) shouldBe 2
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
        val first = placeWholeCart(1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        pay(
            orderId = first,
            userId = 1,
        ).code shouldBe "PAYMENT_UNKNOWN"
        placeWholeCart(1)
        orderStatus(first) shouldBe "PAYING"
    }

    @Test
    fun `같은 사용자가 주문하기를 동시에 여러 번 눌러도 결제 대기 주문은 하나이고 재고도 한 번만 잡힌다`() {
        val productId = product(10_000, availableQuantity = 10)
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuOf(productId),
                quantity = 2,
            ),
        )
        concurrently(5) { placeWholeCart(1) }
        orderDatabase
            .sql("SELECT COUNT(*) FROM orders WHERE user_id = 1 AND status = 'PENDING'")
            .query(Int::class.java)
            .single() shouldBe 1
        availableQuantity(productId) shouldBe 8
    }

    @Test
    fun `다시 주문하는 사용자와 새로 주문하는 사용자가 상품을 엇갈려 잡아도 교착 없이 끝난다`() {
        val firstProductId = product(1_000, availableQuantity = 10_000)
        val secondProductId = product(1_000, availableQuantity = 10_000)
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
                placeWholeCart(reorderingUserId)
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
                            placeWholeCart(userId)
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
        val placing = pool.submit<Long> { placeWholeCart(2) }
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
        val placing = pool.submit<Long> { placeWholeCart(1) }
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
        availableQuantity(productId) shouldBe 98
    }

    @Test
    fun `판매중지된 상품은 주문할 수 없고 재고는 그대로다`() {
        val productId = product(10_000, availableQuantity = 5)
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

        shouldThrow<SkuUnavailableException> { placeWholeCart(1) }

        availableQuantity(productId) shouldBe 5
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

        shouldThrow<SkuUnavailableException> { placeWholeCart(1) }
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

        availableQuantity(productId) shouldBe 99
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
    fun `상품 잠금을 기다리는 동안 가격 변경이 커밋되면 주문서의 가격과 달라 거절하고 주문도 재고 차감도 없다`() {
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
        val placing = pool.submit<Long> { placeWholeCart(1) }
        eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
        commit.countDown()

        changed.get(30, TimeUnit.SECONDS)
        val failure = runCatching { placing.get(30, TimeUnit.SECONDS) }.exceptionOrNull()
        pool.shutdown()

        failure?.cause?.javaClass shouldBe PriceChangedException::class.java
        orderPage(userId = 1).items shouldBe emptyList()
        availableQuantity(productId) shouldBe 100
    }

    @Test
    fun `관리자가 이름만 바꾸면 주문서에 얼린 옛 이름이 아니라 잠금 뒤 읽은 새 이름으로 품목과 대표 이름이 확정된다`() {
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
                changing.countDown()
                commit.await(30, TimeUnit.SECONDS)
            }
        }
        changing.await()
        val placing = pool.submit<Long> { placeWholeCart(1) }
        val orderId = try {
            eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
            commit.countDown()
            changed.get(30, TimeUnit.SECONDS)
            placing.get(30, TimeUnit.SECONDS)
        } finally {
            commit.countDown()
            pool.shutdownNow()
        }

        val order = orderResultOf(orderId)
        order.totalAmount shouldBe 20_000L
        order.items.single().productName shouldBe "새 이름"
        order.items.single().unitPrice shouldBe 10_000L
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
        orderResultOf(firstOrderId).items.single().productName shouldBe "처음 이름"
        orderResultOf(secondOrderId).items.single().productName shouldBe "바뀐 이름"
        listedOrder(firstOrderId).representativeName shouldBe "처음 이름"
        listedOrder(secondOrderId).representativeName shouldBe "바뀐 이름"
    }

    @Test
    fun `상품 잠금을 기다리는 사이 판매중지되면 새 주문도 기존 주문의 대체도 함께 롤백된다`() {
        val productId = product(price = 10_000, availableQuantity = 5)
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
        val placing = pool.submit<Long> { placeWholeCart(1) }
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
        availableQuantity(productId) shouldBe 4
    }

    @Test
    fun `줄 하나라도 판매 불가면 주문 전체를 거절하고 다른 줄의 재고도 그대로이며 판매 불가가 재고 부족보다 먼저다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "중지"),
                NewSku(price = 1_000, availableQuantity = 0, firstOptionValue = "품절"),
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

        shouldThrow<SkuUnavailableException> { placeWholeCart(1) }

        skuStock(fine) shouldBe 5
        skuStock(suspended) shouldBe 5
        orderDatabase.sql("SELECT COUNT(*) FROM orders").query(Int::class.java).single() shouldBe 0
        orderDatabase.sql("DELETE FROM cart_items WHERE user_id = 1 AND sku_id = ?").param(suspended).update()
        orderDatabase.sql("INSERT INTO cart_items (user_id, sku_id, quantity) VALUES (1, ?, 1)").param(soldOut).update()
        shouldThrow<OutOfStockException> { placeWholeCart(1) }
        deleteSkuService(DeleteSkuCommand(productId = created.productId, skuId = soldOut))
        shouldThrow<SkuUnavailableException> { placeWholeCart(1) }
        skuStock(fine) shouldBe 5
    }

    @Test
    fun `승인 거절로 PENDING이 여러 건이 돼도 다음 주문이 모두 대체하고 주문마다 자기 SKU 재고를 돌려준다`() {
        val created = productWithSkus(
            skus = listOf(
                "a",
                "b",
                "c",
            ).map { value -> NewSku(price = 1_000, availableQuantity = 10, firstOptionValue = value) },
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
        val first = placeWholeCart(1)
        payingThenPending(first, "attempt-1")
        cartOnly(skuB to 3)
        val second = placeWholeCart(1)
        payingThenPending(second, "attempt-2")
        cartOnly(skuC to 4)
        val third = placeWholeCart(1)
        returnToPending(first, "attempt-1")
        returnToPending(second, "attempt-2")
        listOf(first, second, third).map { orderId -> orderStatus(orderId) } shouldBe List(3) { "PENDING" }
        listOf(skuA, skuB, skuC).map { skuId -> skuStock(skuId) } shouldBe listOf(8, 7, 6)
        cartOnly(skuA to 1, skuC to 1)

        val fourth = placeWholeCart(1)

        listOf(first, second, third).map { orderId -> orderStatus(orderId) } shouldBe List(3) { "EXPIRED" }
        orderStatus(fourth) shouldBe "PENDING"
        listOf(skuA, skuB, skuC).map { skuId -> skuStock(skuId) } shouldBe listOf(9, 10, 9)
    }

    private fun addToCart(skuId: Long, quantity: Int) {
        addCartItemService(
            AddCartItemCommand(
                userId = 1,
                skuId = skuId,
                quantity = quantity,
            ),
        )
    }

    private fun cartQuantities(): List<Pair<Long, Int>> {
        return getCartService(CartQuery(userId = 1)).map { line -> line.productId to line.quantity }
    }
}
