package com.commerce.order.ordering.application

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.SqlInterceptor
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.order.product.application.dto.ChangeProductCommand
import com.commerce.support.TestClock
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ListOrdersServiceIT : OrderIntegrationTest() {
    private fun ordersOf(userId: Long, count: Int): List<Long> {
        val productId = product(1_000)
        return (1..count).map { orderOf(userId, productId to 1) }
    }

    private fun idsOf(
        userId: Long,
        size: Int,
        before: Long? = null,
        status: OrderStatus? = null,
    ): List<Long> {
        return orderPage(
            userId = userId,
            before = before,
            size = size,
            status = status,
        ).items.map { item -> item.orderId }
    }

    @Test
    fun `주문이 없으면 빈 목록과 null 커서를 준다`() {
        val page = orderPage(userId = 1)

        page.items shouldBe emptyList()
        page.nextCursor shouldBe null
    }

    @Test
    fun `주문 수가 size와 같으면 다음 커서가 없다`() {
        val orderIds = ordersOf(userId = 1, count = 3)

        val page = orderPage(userId = 1, size = 3)

        page.items.map { item -> item.orderId } shouldContainExactly orderIds.reversed()
        page.nextCursor shouldBe null
    }

    @Test
    fun `주문 수가 size보다 하나 많으면 마지막으로 반환한 주문이 다음 커서이고 이어 읽으면 나머지 하나가 나온다`() {
        val orderIds = ordersOf(userId = 1, count = 4)

        val first = orderPage(userId = 1, size = 3)
        first.items.map { item -> item.orderId } shouldContainExactly orderIds.reversed().take(3)
        first.nextCursor shouldBe orderIds[1]

        val second = orderPage(userId = 1, size = 3, before = first.nextCursor)
        second.items.map { item -> item.orderId } shouldContainExactly listOf(orderIds[0])
        second.nextCursor shouldBe null
    }

    @Test
    fun `주문 수가 size의 두 배면 두 쪽으로 정확히 나뉘고 빈 세 번째 쪽이 없다`() {
        val orderIds = ordersOf(userId = 1, count = 4)

        val first = orderPage(userId = 1, size = 2)
        val second = orderPage(userId = 1, size = 2, before = first.nextCursor)

        (first.items + second.items).map { item -> item.orderId } shouldContainExactly orderIds.reversed()
        first.nextCursor shouldBe orderIds[2]
        second.nextCursor shouldBe null
    }

    @Test
    fun `다른 사용자의 더 최근 주문이 후보 창을 채우지 않아 내 목록은 size만큼 나오고 커서도 맞다`() {
        val mine = ordersOf(userId = 1, count = 3)
        ordersOf(userId = 2, count = 3)

        val first = orderPage(userId = 1, size = 2)
        val second = orderPage(userId = 1, size = 2, before = first.nextCursor)

        first.items.map { item -> item.orderId } shouldContainExactly listOf(mine[2], mine[1])
        first.nextCursor shouldBe mine[1]
        second.items.map { item -> item.orderId } shouldContainExactly listOf(mine[0])
        second.nextCursor shouldBe null
    }

    @Test
    fun `before는 배타 경계라 그 주문 자신은 나오지 않는다`() {
        val orderIds = ordersOf(userId = 1, count = 3)

        idsOf(userId = 1, size = 10, before = orderIds[2]) shouldContainExactly listOf(orderIds[1], orderIds[0])
        idsOf(userId = 1, size = 10, before = orderIds[0]) shouldBe emptyList()
    }

    @Test
    fun `상태 필터는 만료와 대체를 포함해 저장된 상태 그대로 거른다`() {
        val productId = product(1_000)
        val superseded = orderOf(1, productId to 1)
        val expired = orderOf(1, productId to 1)
        TestClock.advance(Duration.ofHours(1))
        expireUnpaidOrdersService() shouldBe 1
        val paid = orderOf(1, productId to 1)
        pay(
            orderId = paid,
            userId = 1,
        ).code shouldBe "PAID"
        val pending = orderOf(1, productId to 1)

        orderPage(userId = 1).items.map { item -> item.orderId to item.status } shouldContainExactly listOf(
            pending to "PENDING",
            paid to "PAID",
            expired to "EXPIRED",
            superseded to "EXPIRED",
        )
        idsOf(userId = 1, size = 10, status = OrderStatus.EXPIRED) shouldContainExactly listOf(expired, superseded)
        idsOf(userId = 1, size = 10, status = OrderStatus.PAID) shouldContainExactly listOf(paid)
        idsOf(userId = 1, size = 10, status = OrderStatus.HOLD) shouldBe emptyList()
    }

    @Test
    fun `대체되거나 시간이 지나 만료된 주문의 취소 카운터는 0이다`() {
        val productId = product(1_000)
        val superseded = orderOf(1, productId to 2)
        val expired = orderOf(1, productId to 2)
        TestClock.advance(Duration.ofHours(1))
        expireUnpaidOrdersService() shouldBe 1

        listedOrder(superseded).status shouldBe "EXPIRED"
        listedOrder(expired).status shouldBe "EXPIRED"
        listOf(superseded, expired).forEach { orderId ->
            listedOrder(orderId).canceledUnitCount shouldBe 0
            listedOrder(orderId).canceledAmount shouldBe 0L
        }
    }

    @Test
    fun `대표 이름은 가장 작은 품목의 주문 시점 이름이고 상품 이름을 바꿔도 변하지 않는다`() {
        val firstProductId = product(price = 3_000, name = "첫째 상품")
        val secondProductId = product(price = 2_000, name = "둘째 상품")
        val orderId = orderOf(1, secondProductId to 1, firstProductId to 2)
        changeProductService(
            ChangeProductCommand(
                productId = firstProductId,
                name = "바뀐 이름",
            ),
        )

        val listed = listedOrder(orderId)

        listed.representativeName shouldBe "첫째 상품"
        listed.lineItemCount shouldBe 2
        listed.totalAmount shouldBe 8_000L
        orderResultOf(orderId).items.map { item -> item.productName } shouldContainExactly
            listOf("첫째 상품", "둘째 상품")
    }

    @Test
    fun `두 사용자의 목록은 서로 섞이지 않는다`() {
        val first = ordersOf(userId = 1, count = 2)
        val second = ordersOf(userId = 2, count = 3)

        idsOf(userId = 1, size = 10) shouldContainExactly first.reversed()
        idsOf(userId = 2, size = 10) shouldContainExactly second.reversed()
        idsOf(userId = 1, size = 10, before = second.last()) shouldContainExactly first.reversed()
        idsOf(userId = 3, size = 10) shouldBe emptyList()
    }

    @Test
    fun `첫 쪽을 읽은 뒤 새 주문이 생겨도 이어 읽는 쪽에는 끼지 않고 처음 있던 주문은 빠지지 않는다`() {
        val original = ordersOf(userId = 1, count = 5)
        val first = orderPage(userId = 1, size = 2)
        val created = ordersOf(userId = 1, count = 2)

        val second = orderPage(userId = 1, size = 2, before = first.nextCursor)
        val third = orderPage(userId = 1, size = 2, before = second.nextCursor)

        val read = (first.items + second.items + third.items).map { item -> item.orderId }
        read shouldContainExactly original.reversed()
        read.intersect(created.toSet()) shouldBe emptySet()
        idsOf(userId = 1, size = 2) shouldContainExactly created.reversed()
    }

    @Test
    fun `상태 필터에서는 커서 위로 새로 들어온 주문은 안 보이고 커서 아래에서 빠져나간 주문은 건너뛴다`() {
        val productId = product(1_000)
        val paidOrderIds = (1..3).map {
            val orderId = orderOf(1, productId to 1)
            pay(
                orderId = orderId,
                userId = 1,
            ).code shouldBe "PAID"
            orderId
        }
        val later = orderOf(1, productId to 1)
        val first = orderPage(userId = 1, size = 1, status = OrderStatus.PAID)
        first.items.map { item -> item.orderId } shouldContainExactly listOf(paidOrderIds[2])

        pay(
            orderId = later,
            userId = 1,
        ).code shouldBe "PAID"
        cancelOrderService(
            CancelOrderCommand(
                orderId = paidOrderIds[1],
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )

        idsOf(
            userId = 1,
            size = 5,
            before = first.nextCursor,
            status = OrderStatus.PAID,
        ) shouldContainExactly listOf(paidOrderIds[0])
        idsOf(
            userId = 1,
            size = 5,
            status = OrderStatus.PAID,
        ) shouldContainExactly listOf(later, paidOrderIds[2], paidOrderIds[0])
    }

    @Test
    fun `후보를 고른 뒤 행을 읽기 전에 취소가 커밋돼도 같은 스냅샷이라 응답 상태와 다음 커서가 일관된다`() {
        val productId = product(1_000)
        val paidOrderIds = (1..4).map {
            val orderId = orderOf(1, productId to 1)
            pay(
                orderId = orderId,
                userId = 1,
            ).code shouldBe "PAID"
            orderId
        }
        val pool = Executors.newSingleThreadExecutor()
        SqlInterceptor.beforeNext(Regex(" in \\(")) {
            pool
                .submit {
                    cancelOrderService(
                        CancelOrderCommand(
                            orderId = paidOrderIds[2],
                            userId = 1,
                            idempotencyKey = UUID.randomUUID().toString(),
                            quantities = null,
                            fault = CancelFault.CUSTOMER,
                        ),
                    )
                }.get(30, TimeUnit.SECONDS)
        }

        val page = orderPage(
            userId = 1,
            size = 2,
            status = OrderStatus.PAID,
        )
        pool.shutdown()

        listedOrder(paidOrderIds[2]).status shouldBe "CANCELED"
        page.items.map { item -> item.orderId to item.status } shouldContainExactly listOf(
            paidOrderIds[3] to "PAID",
            paidOrderIds[2] to "PAID",
        )
        page.nextCursor shouldBe paidOrderIds[2]
        idsOf(
            userId = 1,
            size = 5,
            before = page.nextCursor,
            status = OrderStatus.PAID,
        ) shouldContainExactly listOf(paidOrderIds[1], paidOrderIds[0])
    }

    @Test
    fun `쿠폰을 예약해도 할인은 승인 시작 때 반영되고 승인이 실패해 되돌아오면 금액이 원복된다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        listedOrder(orderId).let { listed ->
            listed.discountAmount shouldBe 0L
            listed.amountAfterDiscount shouldBe 20_000L
        }

        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        )
        prepared.amount shouldBe 17_000L
        listedOrder(orderId).let { listed ->
            listed.status shouldBe "PENDING"
            listed.discountAmount shouldBe 0L
            listed.amountAfterDiscount shouldBe 20_000L
        }

        fakeTossPayments.inject(Fault.CARD_COMPANY_TIMEOUT)
        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = prepared.amount!!,
            ),
        ).code shouldBe "PAYMENT_UNKNOWN"
        listedOrder(orderId).let { listed ->
            listed.status shouldBe "PAYING"
            listed.totalAmount shouldBe 20_000L
            listed.discountAmount shouldBe 3_000L
            listed.amountAfterDiscount shouldBe 17_000L
        }

        fakeTossPayments.resolveCardCompany(
            orderId = prepared.attemptId!!,
            approved = false,
        )
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePaymentsService()
        listedOrder(orderId).let { listed ->
            listed.status shouldBe "PENDING"
            listed.discountAmount shouldBe 0L
            listed.amountAfterDiscount shouldBe 20_000L
            listed.canceledUnitCount shouldBe 0
        }
    }

    @Test
    fun `결제가 끝나면 합계와 할인과 결제 금액이 주문 행의 값 그대로 보인다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, product(20_000) to 1)

        val listed = listedOrder(orderId)

        listed.status shouldBe "PAID"
        listed.totalAmount shouldBe 20_000L
        listed.discountAmount shouldBe 3_000L
        listed.amountAfterDiscount shouldBe 17_000L
        listed.canceledAmount shouldBe 0L
    }
}
