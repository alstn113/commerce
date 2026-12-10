package com.commerce.order.ordering.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.common.application.exception.BaseException
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.exception.OutOfStockException
import com.commerce.order.ordering.application.exception.PriceChangedException
import com.commerce.order.product.application.dto.ChangeProductCommand
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.application.exception.SkuUnavailableException
import com.commerce.order.product.domain.ProductStatus
import com.commerce.support.concurrently
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SkuAdminRaceIT : OrderIntegrationTest() {
    private data class ReversedProduct(val productId: Long, val skuIds: List<Long>)

    private fun reversedProduct(availableQuantity: Int = 100): ReversedProduct {
        val created = productWithSkus(
            skus = listOf("z", "y", "x").map { value ->
                NewSku(price = 1_000, availableQuantity = availableQuantity, firstOptionValue = value)
            },
            optionNames = listOf("옵션"),
        )
        return ReversedProduct(created.productId, created.skuIds)
    }

    private fun add(userId: Long, skuId: Long, quantity: Int = 1) {
        addCartItemService(
            AddCartItemCommand(
                userId = userId,
                skuId = skuId,
                quantity = quantity,
            ),
        )
    }

    private fun place(userId: Long): Long {
        return placeWholeCart(userId)
    }

    private fun mismatchedStatuses(): Int {
        return orderDatabase
            .sql(
                "SELECT COUNT(*) FROM skus s JOIN products p ON p.id = s.product_id WHERE s.product_status <> p.status",
            ).query(Int::class.java)
            .single()
    }

    private fun unexpectedFailures(results: List<Result<Any>>): List<String> {
        return results.mapNotNull { result ->
            result.exceptionOrNull()?.takeUnless { failure -> failure is BaseException }?.toString()
        }
    }

    private fun placeWhileAdminChanges(skuId: Long, change: () -> Unit): Result<Long> {
        add(userId = 1, skuId = skuId, quantity = 2)
        val changing = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val changed = pool.submit<Unit> {
            transactionTemplate.execute {
                change()
                changing.countDown()
                commit.await(30, TimeUnit.SECONDS)
            }
        }
        changing.await()
        val placing = pool.submit<Long> { place(userId = 1) }
        try {
            eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
            commit.countDown()
            changed.get(30, TimeUnit.SECONDS)
            return runCatching { placing.get(30, TimeUnit.SECONDS) }
        } finally {
            commit.countDown()
            pool.shutdownNow()
        }
    }

    @ParameterizedTest(name = "같은 상품의 옵션인가: {0}")
    @ValueSource(booleans = [false, true])
    fun `한 SKU의 잠금을 기다리는 동안 다른 SKU의 주문은 먼저 완료된다`(sameProduct: Boolean) {
        val (hotSku, otherSku) = if (sameProduct) {
            productWithSkus(
                skus = listOf(
                    NewSku(price = 10_000, availableQuantity = 2, firstOptionValue = "빨강", secondOptionValue = "M"),
                    NewSku(price = 10_000, availableQuantity = 2, firstOptionValue = "파랑", secondOptionValue = "M"),
                ),
            ).skuIds
        } else {
            listOf(skuOf(product(10_000, availableQuantity = 2)), skuOf(product(10_000, availableQuantity = 2)))
        }
        add(1, hotSku)
        add(2, otherSku)
        val locked = CountDownLatch(1)
        val release = CountDownLatch(1)
        Executors.newVirtualThreadPerTaskExecutor().use { pool ->
            val blocker = pool.submit<Unit> {
                transactionTemplate.execute {
                    orderDatabase
                        .sql("SELECT id FROM skus WHERE id = ? FOR UPDATE")
                        .param(hotSku)
                        .query(Long::class.java)
                        .single()
                    locked.countDown()
                    check(release.await(15, TimeUnit.SECONDS))
                }
            }
            try {
                locked.await(5, TimeUnit.SECONDS) shouldBe true
                val hotOrder = pool.submit<Long> { place(1) }
                eventually(5_000) { (lockWaiters("skus") > 0) shouldBe true }
                val otherOrder = pool.submit<Long> { place(2) }.get(5, TimeUnit.SECONDS)
                orderStatus(otherOrder) shouldBe "PENDING"
                hotOrder.isDone shouldBe false
                release.countDown()
                orderStatus(hotOrder.get(5, TimeUnit.SECONDS)) shouldBe "PENDING"
            } finally {
                release.countDown()
            }
            blocker.get(5, TimeUnit.SECONDS)
        }
        skuStock(hotSku) shouldBe 1
        skuStock(otherSku) shouldBe 1
    }

    @Test
    fun `관리자가 상품 이름과 옵션 축 이름을 바꾸는 동안 들어온 주문은 둘 다 새 값으로 확정된다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
            ),
        )
        val skuId = created.skuIds.single()

        val orderId = placeWhileAdminChanges(skuId) {
            changeProductService(
                ChangeProductCommand(
                    productId = created.productId,
                    name = "새 이름",
                    optionNames = listOf("컬러", "크기"),
                ),
            )
        }.getOrThrow()

        val order = orderResultOf(orderId)
        order.totalAmount shouldBe 20_000L
        order.items.single().productName shouldBe "새 이름"
        order.items.single().optionSummary shouldBe "컬러: 빨강 / 크기: M"
    }

    @Test
    fun `관리자가 가격까지 함께 바꾸는 동안 들어온 주문은 얼린 가격과 달라 거절되고 새 주문서의 주문은 새 값으로 확정된다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
            ),
        )
        val skuId = created.skuIds.single()

        val placed = placeWhileAdminChanges(skuId) {
            changeProductService(
                ChangeProductCommand(
                    productId = created.productId,
                    name = "새 이름",
                    optionNames = listOf("컬러", "크기"),
                ),
            )
            changeSkuService(ChangeSkuCommand(productId = created.productId, skuId = skuId, price = 15_000))
        }

        (placed.exceptionOrNull()?.cause is PriceChangedException) shouldBe true
        availableQuantity(created.productId) shouldBe 5
        val orderId = place(userId = 1)
        val order = orderResultOf(orderId)
        order.totalAmount shouldBe 30_000L
        order.items.single().productName shouldBe "새 이름"
        order.items.single().unitPrice shouldBe 15_000L
        order.items.single().optionSummary shouldBe "컬러: 빨강 / 크기: M"
    }

    @Test
    fun `주문이 마지막 재고를 먼저 잡고 있으면 판매 중지는 기다렸다가 적용되고 주문은 그대로 성립한다`() {
        val created =
            productWithSkus(skus = listOf(NewSku(price = 1_000, availableQuantity = 1)), optionNames = emptyList())
        add(userId = 1, skuId = created.skuIds.single())
        val placed = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val placing = pool.submit<Long> {
            transactionTemplate.execute {
                val orderId = place(userId = 1)
                placed.countDown()
                release.await(30, TimeUnit.SECONDS)
                orderId
            }
        }
        placed.await()
        val suspending = pool.submit<Unit> {
            changeProductService(ChangeProductCommand(productId = created.productId, status = ProductStatus.SUSPENDED))
        }
        try {
            eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
            release.countDown()
            val orderId = checkNotNull(placing.get(30, TimeUnit.SECONDS))
            suspending.get(30, TimeUnit.SECONDS)
            orderStatus(orderId) shouldBe "PENDING"
        } finally {
            release.countDown()
            pool.shutdownNow()
        }

        availableQuantity(created.productId) shouldBe 0
        mismatchedStatuses() shouldBe 0
    }

    @Test
    fun `판매 중지가 먼저 잠그고 있으면 기다리던 주문은 판매 불가로 거절되고 재고는 그대로다`() {
        val created =
            productWithSkus(skus = listOf(NewSku(price = 1_000, availableQuantity = 1)), optionNames = emptyList())
        add(userId = 1, skuId = created.skuIds.single())
        val suspending = CountDownLatch(1)
        val commit = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val suspended = pool.submit<Unit> {
            transactionTemplate.execute {
                changeProductService(
                    ChangeProductCommand(productId = created.productId, status = ProductStatus.SUSPENDED),
                )
                suspending.countDown()
                commit.await(30, TimeUnit.SECONDS)
            }
        }
        suspending.await()
        val placing = pool.submit<Long> { place(userId = 1) }
        val failure = try {
            eventually(10_000) { (lockWaiters("skus") > 0) shouldBe true }
            commit.countDown()
            suspended.get(30, TimeUnit.SECONDS)
            runCatching { placing.get(30, TimeUnit.SECONDS) }.exceptionOrNull()
        } finally {
            commit.countDown()
            pool.shutdownNow()
        }

        failure?.cause?.javaClass shouldBe SkuUnavailableException::class.java
        availableQuantity(created.productId) shouldBe 1
        orderDatabase.sql("SELECT COUNT(*) FROM orders").query(Int::class.java).single() shouldBe 0
        mismatchedStatuses() shouldBe 0
    }

    @Test
    fun `품절된 SKU의 주문 요청은 SKU 행 잠금을 기다리지 않고 바로 거절된다`() {
        val created =
            productWithSkus(skus = listOf(NewSku(price = 1_000, availableQuantity = 0)), optionNames = emptyList())
        val skuId = created.skuIds.single()
        add(userId = 1, skuId = skuId)
        val holding = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        val admin = pool.submit<Unit> {
            transactionTemplate.execute {
                changeSkuService(ChangeSkuCommand(productId = created.productId, skuId = skuId, price = 2_000))
                holding.countDown()
                release.await(30, TimeUnit.SECONDS)
            }
        }
        holding.await()
        val failure = try {
            runCatching { pool.submit<Long> { place(userId = 1) }.get(10, TimeUnit.SECONDS) }.exceptionOrNull()
        } finally {
            release.countDown()
        }

        admin.get(30, TimeUnit.SECONDS)
        pool.shutdown()
        failure?.cause?.javaClass shouldBe OutOfStockException::class.java
        lockWaiters("skus") shouldBe 0
    }

    @Test
    fun `판매 중지와 마지막 재고 주문이 마음대로 겹쳐도 재고는 음수가 되지 않고 상태 복제는 어긋나지 않는다`() {
        repeat(ROUNDS) {
            val created =
                productWithSkus(skus = listOf(NewSku(price = 1_000, availableQuantity = 1)), optionNames = emptyList())
            val skuId = created.skuIds.single()
            val userId = 100L + created.productId
            add(userId = userId, skuId = skuId)

            val results = concurrently(2) { index ->
                runCatching<Any> {
                    if (index == 0) {
                        place(userId = userId)
                    } else {
                        changeProductService(
                            ChangeProductCommand(productId = created.productId, status = ProductStatus.SUSPENDED),
                        )
                    }
                }
            }

            unexpectedFailures(results) shouldBe emptyList()
            val ordered = results.first().isSuccess
            skuStock(skuId) shouldBe if (ordered) 0 else 1
        }
        mismatchedStatuses() shouldBe 0
    }

    @Test
    fun `관리자의 상품 상태 변경이 모든 SKU를 잠그는 동안 SKU 순서가 옵션 순서와 반대여도 다SKU 주문과 교착하지 않는다`() {
        val (productId, skuIds) = reversedProduct(availableQuantity = 10_000)
        val pool = Executors.newFixedThreadPool(8)
        repeat(ROUNDS) { round ->
            val userIds = (0 until 6).map { index -> 1_000L + round * 10 + index }
            userIds.forEachIndexed { index, userId ->
                val lines = if (index % 2 == 0) listOf(skuIds[0], skuIds[2]) else listOf(skuIds[1], skuIds[2])
                lines.forEach { skuId -> add(userId = userId, skuId = skuId) }
            }
            val start = CountDownLatch(1)
            val orders = userIds.map { userId ->
                pool.submit<Result<Any>> {
                    start.await()
                    runCatching<Any> { place(userId = userId) }
                }
            }
            val toggles = (0 until 2).map {
                pool.submit<Result<Any>> {
                    start.await()
                    runCatching<Any> {
                        changeProductService(
                            ChangeProductCommand(
                                productId = productId,
                                status = if (round % 2 == 0) ProductStatus.SUSPENDED else ProductStatus.ON_SALE,
                            ),
                        )
                    }
                }
            }
            start.countDown()
            unexpectedFailures((orders + toggles).map { job -> job.get(60, TimeUnit.SECONDS) }) shouldBe emptyList()
            changeProductService(ChangeProductCommand(productId = productId, status = ProductStatus.ON_SALE))
        }
        pool.shutdown()
        mismatchedStatuses() shouldBe 0
    }

    @Test
    fun `부분 취소가 SKU를 역순으로 돌려주는 동안 들어온 새 주문과도 교착하지 않는다`() {
        val (_, skuIds) = reversedProduct(availableQuantity = 10_000)
        val pool = Executors.newFixedThreadPool(8)
        repeat(ROUNDS) { round ->
            val buyer = 5_000L + round
            skuIds.forEach { skuId -> add(userId = buyer, skuId = skuId) }
            val orderId = place(userId = buyer)
            pay(orderId = orderId, userId = buyer).code shouldBe "PAID"
            val items = orderResultOf(orderId).items
            val others = (0 until 5).map { index -> 6_000L + round * 10 + index }
            others.forEach { userId ->
                listOf(skuIds[2], skuIds[0]).forEach { skuId -> add(userId = userId, skuId = skuId) }
            }
            val start = CountDownLatch(1)
            val cancel = pool.submit<Result<Any>> {
                start.await()
                runCatching<Any> {
                    cancelOrderService(
                        CancelOrderCommand(
                            orderId = orderId,
                            userId = buyer,
                            idempotencyKey = UUID.randomUUID().toString(),
                            quantities = items.reversed().associate { item -> item.itemId to 1 },
                            fault = CancelFault.CUSTOMER,
                        ),
                    )
                }
            }
            val placing = others.map { userId ->
                pool.submit<Result<Any>> {
                    start.await()
                    runCatching<Any> { place(userId = userId) }
                }
            }
            start.countDown()
            unexpectedFailures((placing + cancel).map { job -> job.get(60, TimeUnit.SECONDS) }) shouldBe emptyList()
        }
        pool.shutdown()
    }

    @Test
    fun `같은 사용자의 결제 승인과 새 주문이 겹쳐도 교착하지 않는다`() {
        val (_, skuIds) = reversedProduct(availableQuantity = 10_000)
        val pool = Executors.newFixedThreadPool(2)
        repeat(ROUNDS) { round ->
            val userId = 7_000L + round
            skuIds.forEach { skuId -> add(userId = userId, skuId = skuId) }
            val orderId = place(userId = userId)
            val start = CountDownLatch(1)
            val paying = pool.submit<Result<Any>> {
                start.await()
                runCatching<Any> { pay(orderId = orderId, userId = userId) }
            }
            val placing = pool.submit<Result<Any>> {
                start.await()
                runCatching<Any> { place(userId = userId) }
            }
            start.countDown()
            unexpectedFailures(listOf(paying, placing).map { job -> job.get(60, TimeUnit.SECONDS) }) shouldBe
                emptyList()
        }
        pool.shutdown()
    }

    companion object {
        private const val ROUNDS = 12
    }
}
