package com.commerce.order.ordering.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.payment.application.AttemptReleaseHandler
import com.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.domain.Sku
import com.commerce.support.Containers
import com.commerce.support.TestClock
import com.commerce.support.TopicReader
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class ExpireUnpaidOrdersServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var orderRepository: OrderRepository

    @Autowired lateinit var attemptReleaseHandler: AttemptReleaseHandler

    @Autowired lateinit var orderEventRecorder: OrderEventRecorder

    @Test
    fun `쿠폰 해제 기록이 실패하면 주문 만료·재고 복구·사건·시도 전이를 함께 되돌린다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        val eventsBefore = orderEvents(orderId)
        val failingAfterRelease = OrderExpiryHandler(
            orderRepository = orderRepository,
            unpaidAttemptReleaser = object : UnpaidAttemptReleaser by attemptReleaseHandler {
                override fun releaseUnpaid(orderId: Long) {
                    attemptReleaseHandler.releaseUnpaid(orderId)
                    error("해제 outbox 기록 실패")
                }
            },
            orderEventRecorder = orderEventRecorder,
        )

        shouldThrow<IllegalStateException> {
            transactionTemplate.execute {
                failingAfterRelease.expire(
                    orderId = orderId,
                    now = TestClock.instant(),
                )
            }
        }

        orderStatus(orderId) shouldBe "PENDING"
        availableQuantity(productId) shouldBe 0
        orderEvents(orderId) shouldBe eventsBefore
        attempts(orderId).single().status shouldBe "READY"
        outboxRows() shouldBe emptyList()
    }

    private fun orderEvents(orderId: Long): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM order_outbox_events WHERE order_id = ?")
            .param(orderId)
            .query(Int::class.java)
            .single()
    }

    @Test
    fun `관리자가 입력 상한까지 조정한 뒤에도 먼저 확보한 재고를 복원한다`() {
        val productId = product(20_000, availableQuantity = 1)
        val orderId = orderOf(1, productId to 1)
        val skuId = skuOf(productId)
        changeSkuService(
            ChangeSkuCommand(productId = productId, skuId = skuId, availableQuantity = Sku.MAX_STOCK_INPUT),
        )

        TestClock.advance(Duration.ofMinutes(16))

        expireUnpaidOrdersService() shouldBe 1
        orderStatus(orderId) shouldBe "EXPIRED"
        skuStock(skuId) shouldBe Sku.MAX_STOCK_INPUT + 1
    }

    @Test
    fun `승인하지 않은 주문은 결제 기한에 만료되고 쿠폰과 재고가 돌아온다`() {
        val productId = product(20_000, availableQuantity = 1)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        )
        TestClock.advance(Duration.ofMinutes(15).minusSeconds(1))

        expireUnpaidOrdersService() shouldBe 0
        orderStatus(orderId) shouldBe "PENDING"

        TestClock.advance(Duration.ofSeconds(1))

        expireUnpaidOrdersService() shouldBe 1
        orderStatus(orderId) shouldBe "EXPIRED"
        availableQuantity(productId) shouldBe 1
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"

        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = prepared.amount!!,
            ),
        ).code shouldBe "ATTEMPT_NOT_READY"
        fakeTossPayments.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `예약 직후 만료 배치가 끼어들어도 해제는 한 번만 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponClient.afterReserve = {
            TestClock.advance(Duration.ofMinutes(16))
            expireUnpaidOrdersService()
        }
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "ORDER_EXPIRED"
        outboxRows().map { row -> row.first } shouldBe listOf("release")
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
        attempts(orderId).single().status shouldBe "CLOSED"
    }

    @Test
    fun `미결제 만료도 사건을 남겨 알림이 가게 한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()

        TopicReader(Containers.kafka.bootstrapServers, "order-events").use { events ->
            relayOrderEventsService()

            val published = events.valuesOf(orderId.toString(), count = 1)

            published.map { event -> jacksonObjectMapper().readTree(event).get("type").asString() } shouldContainExactly
                listOf("ORDER_EXPIRED")
        }
    }
}
