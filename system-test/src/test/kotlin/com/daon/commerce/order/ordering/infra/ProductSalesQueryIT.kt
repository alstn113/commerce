package com.daon.commerce.order.ordering.infra

import com.daon.commerce.order.cancel.application.dto.CancelOrderCommand
import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.ordering.application.dto.ProductSaleResult
import com.daon.commerce.order.ordering.application.port.ProductSalesRepository
import com.daon.commerce.order.ordering.domain.ProductSalesCursor
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant

class ProductSalesQueryIT : AbstractIntegrationTest() {
    @Autowired lateinit var productSalesRepository: ProductSalesRepository

    @Test
    fun `결제 완료된 주문은 상품별 수량으로 합산한다`() {
        val firstProductId = product(1_000)
        val secondProductId = product(2_000)
        payNewOrder(1, firstProductId to 2, secondProductId to 1)
        payNewOrder(2, firstProductId to 3)

        salesBetween(from = TestClock.instant(), to = TestClock.instant().plusSeconds(1)) shouldBe
            mapOf(firstProductId to 5L, secondProductId to 1L)
    }

    @Test
    fun `부분 취소한 수량은 빠지고 전체 취소한 주문은 나오지 않는다`() {
        val firstProductId = product(1_000)
        val secondProductId = product(2_000)
        val partialOrderId = payNewOrder(1, firstProductId to 3)
        val canceledOrderId = payNewOrder(2, secondProductId to 2)

        cancel(orderId = partialOrderId, userId = 1, quantity = 1)
        cancel(orderId = canceledOrderId, userId = 2, quantity = null)

        salesBetween(from = TestClock.instant(), to = TestClock.instant().plusSeconds(1)) shouldBe
            mapOf(firstProductId to 2L)
    }

    @Test
    fun `결제하지 않았거나 만료된 주문은 세지 않는다`() {
        val productId = product(1_000)
        orderOf(1, productId to 4)
        val expiredOrderId = orderOf(2, productId to 5)
        TestClock.advance(Duration.ofHours(1))
        expireUnpaidOrdersService()
        orderStatus(expiredOrderId) shouldBe "EXPIRED"
        val paidProductId = product(2_000)
        payNewOrder(3, paidProductId to 1)

        salesBetween(from = TestClock.instant().minusSeconds(1), to = TestClock.instant().plusSeconds(1)) shouldBe
            mapOf(paidProductId to 1L)
    }

    @Test
    fun `창은 승인 시각의 시작 포함 끝 제외이고 창 밖에서 한 취소도 같은 창의 판매를 줄인다`() {
        val productId = product(1_000)
        val windowStart = TestClock.instant()
        val atStartOrderId = payNewOrder(1, productId to 1)
        TestClock.advance(Duration.ofHours(1))
        payNewOrder(2, productId to 2)
        TestClock.advance(Duration.ofHours(1))
        val windowEnd = TestClock.instant()
        payNewOrder(3, productId to 4)
        val beforeStart = windowStart.minusSeconds(1)

        salesBetween(from = windowStart, to = windowEnd) shouldBe mapOf(productId to 3L)
        salesBetween(from = beforeStart, to = windowStart) shouldBe emptyMap()
        salesBetween(from = windowEnd, to = windowEnd.plusSeconds(1)) shouldBe mapOf(productId to 4L)

        TestClock.advance(Duration.ofDays(2))
        cancel(orderId = atStartOrderId, userId = 1, quantity = null)

        salesBetween(from = windowStart, to = windowEnd) shouldBe mapOf(productId to 2L)
    }

    @Test
    fun `쿠폰 확정이 거절된 보류 주문은 승인 취소 전까지 판매로 세고 취소하면 뺀다`() {
        val productId = product(10_000)
        val userCouponId = issued(
            templateId = template(value = 3_000),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 2)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        orderDatabase
            .sql("UPDATE outbox SET payload = ? WHERE command = 'confirm'")
            .param("{\"discountAmount\":1,\"seq\":2}")
            .update()
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"
        val from = approvedAt(orderId)
        val to = from.plusSeconds(1)

        salesBetween(from = from, to = to) shouldBe mapOf(productId to 2L)

        cancelHeldOrdersService()

        salesBetween(from = from, to = to) shouldBe emptyMap()
    }

    @Test
    fun `같은 시각에 승인된 주문도 쪽으로 나눠 읽으면 빠짐없이 한 번씩만 센다`() {
        val productId = product(1_000)
        val pageOrders = 2
        repeat(5) { index -> payNewOrder(index + 1L, productId to index + 1) }
        val from = TestClock.instant()
        val to = from.plusSeconds(1)

        val pages = mutableListOf<List<ProductSaleResult>>()
        var cursor: ProductSalesCursor? = null
        do {
            val page = productSalesRepository.findSalesPage(
                from = from,
                to = to,
                cursor = cursor,
                pageOrders = pageOrders,
            )
            pages.add(page.items)
            cursor = page.nextCursor?.let { text -> ProductSalesCursor.parse(text) }
        } while (cursor != null)

        pages.size shouldBe 3
        pages.flatten().sumOf { sale -> sale.quantity } shouldBe 15L
        pages.flatten().all { sale -> sale.productId == productId } shouldBe true
    }

    @Test
    fun `상위 판매는 수량이 많은 순이고 같으면 상품 ID 순이며 limit까지만 준다`() {
        val firstProductId = product(1_000)
        val secondProductId = product(2_000)
        val thirdProductId = product(3_000)
        payNewOrder(1, firstProductId to 2, secondProductId to 2, thirdProductId to 5)
        payNewOrder(2, firstProductId to 1)
        val from = TestClock.instant()
        val to = from.plusSeconds(1)

        productSalesRepository.findTopSales(from = from, to = to, limit = 10) shouldBe listOf(
            ProductSaleResult(productId = thirdProductId, quantity = 5),
            ProductSaleResult(productId = firstProductId, quantity = 3),
            ProductSaleResult(productId = secondProductId, quantity = 2),
        )
        productSalesRepository.findTopSales(from = from, to = to, limit = 2) shouldBe listOf(
            ProductSaleResult(productId = thirdProductId, quantity = 5),
            ProductSaleResult(productId = firstProductId, quantity = 3),
        )
    }

    private fun salesBetween(
        from: Instant,
        to: Instant,
    ): Map<Long, Long> {
        val sales = mutableMapOf<Long, Long>()
        var cursor: ProductSalesCursor? = null
        do {
            val page = productSalesRepository.findSalesPage(
                from = from,
                to = to,
                cursor = cursor,
                pageOrders = PAGE_ORDERS,
            )
            page.items.forEach { sale -> sales.merge(sale.productId, sale.quantity, Long::plus) }
            cursor = page.nextCursor?.let { text -> ProductSalesCursor.parse(text) }
        } while (cursor != null)
        return sales
    }

    private fun payNewOrder(
        userId: Long,
        vararg lines: Pair<Long, Int>,
    ): Long {
        val orderId = orderOf(userId, *lines)
        pay(
            orderId = orderId,
            userId = userId,
        ).code shouldBe "PAID"
        return orderId
    }

    private fun cancel(
        orderId: Long,
        userId: Long,
        quantity: Int?,
    ) {
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = userId,
                quantities = quantity?.let { count -> mapOf(units(orderId).first().itemId to count) },
                fault = CancelFault.CUSTOMER,
            ),
        )
    }

    companion object {
        private const val PAGE_ORDERS = 100
    }
}
