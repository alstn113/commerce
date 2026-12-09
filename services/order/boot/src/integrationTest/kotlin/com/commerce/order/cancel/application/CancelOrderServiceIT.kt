package com.commerce.order.cancel.application

import com.commerce.order.CouponSimulator
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.SqlInterceptor
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.cancel.application.exception.CancelNeedsReviewException
import com.commerce.order.cancel.application.exception.IdempotencyKeyReusedException
import com.commerce.order.cancel.application.exception.OrderNotCancelableException
import com.commerce.order.cart.application.dto.AddCartItemCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.toTimestamp
import com.commerce.support.TestClock
import com.commerce.support.concurrently
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.sql.SQLException
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CancelOrderServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var pgCancelHandler: PgCancelHandler

    @Test
    fun `외부에서 먼저 취소된 결제는 이번 주문 수량의 환불로 기록하지 않는다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val result = pay(orderId = orderId, userId = 1)
        val attemptId = checkNotNull(result.attemptId)
        fakeTossPayments.cancel(
            paymentKey = paymentKey(attemptId),
            cancelReason = "상점 관리자 외부 취소",
            cancelAmount = 20_000,
            idempotencyKey = "external-cancel",
        )

        shouldThrow<CancelNeedsReviewException> { cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER) }
        orderStatus(orderId) shouldBe "PAID"
        orderEventData(orderId = orderId, type = "ORDER_CANCELED") shouldBe emptyList()
    }

    @Test
    fun `전체 취소가 끝난 시점에 쿠폰이 유효하면 복원한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, product(20_000) to 1)
        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER) shouldBe 17_000L
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
        orderResultOf(orderId).couponResult shouldBe "RESTORED"
    }

    @Test
    fun `복원은 도착 시각이 아니라 취소 완료 시각으로 판정한다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofHours(23).plusMinutes(59))
        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER)
        TestClock.advance(Duration.ofMinutes(2))
        relayAll()
        orderResultOf(orderId).couponResult shouldBe "RESTORED"
        couponStatus(userCouponId) shouldBe "EXPIRED"
    }

    @Test
    fun `이미 만료된 쿠폰은 고객 귀책이면 복원하지 않는다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER)
        relayAll()
        orderResultOf(orderId).couponResult shouldBe "NOT_RESTORED"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `이미 만료된 쿠폰은 판매자 귀책이면 보상 쿠폰을 한 장만 준다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        cancelAll(orderId = orderId, fault = CancelFault.SELLER)
        relayAll()
        orderResultOf(orderId).couponResult shouldBe "COMPENSATED"
        outboxRows().count { row -> row.first == "restore" } shouldBe 1
        CouponSimulator.compensationCouponIds().size shouldBe 1
    }

    @Test
    fun `부분 취소는 수량별 안분 금액만 환불하고 마지막 수량에서 복원을 한 번 보낸다`() {
        val bigProductId = product(101)
        val smallProductId = product(1)
        val userCouponId = issued(
            templateId = template(type = "RATE", value = 50, min = 0),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, bigProductId to 3, smallProductId to 1)

        val orderUnits = orderResultOf(orderId).units
        orderUnits.map { unit -> unit.discount } shouldBe listOf(51L, 51L, 50L, 0L)
        orderUnits.sumOf { unit -> unit.amountAfterDiscount } shouldBe 152L

        val bigItemId = orderUnits.first().orderItemId
        val smallItemId = orderUnits.last().orderItemId
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(bigItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe 51L
        relayAll()
        orderStatus(orderId) shouldBe "PAID"
        couponStatus(userCouponId) shouldBe "USED"
        outboxRows().count { row -> row.first == "restore" } shouldBe 0

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(bigItemId to 2, smallItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe 101L
        relayAll()
        orderStatus(orderId) shouldBe "CANCELED"
        outboxRows().count { row -> row.first == "restore" } shouldBe 1
        couponStatus(userCouponId) shouldBe "ISSUED"
        val attemptId = attempts(orderId).single().attemptId
        fakeTossPayments.canceledAmount(attemptId) shouldBe 152L
    }

    @Test
    fun `취소 사건에는 승인 시각과 이번 호출로 취소한 상품별 수량만 실린다`() {
        val smallProductId = product(1_000)
        val bigProductId = product(5_000)
        val orderId = orderOf(1, smallProductId to 1, bigProductId to 3)
        pay(
            orderId = orderId,
            userId = 1,
        )
        val paidAt = approvedAt(orderId)
        val bigItemId = units(orderId).last().orderItemId
        TestClock.advance(Duration.ofHours(2))

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(bigItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        val partial = orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").single()
        partial.get("paidAt").asString() shouldBe paidAt.toString()
        partial.get("canceledUnits").asInt() shouldBe 1
        eventItems(partial) shouldBe listOf(bigProductId to 1)

        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER)
        val canceled = orderEventData(orderId = orderId, type = "ORDER_CANCELED").single()
        canceled.get("paidAt").asString() shouldBe paidAt.toString()
        eventItems(canceled) shouldBe listOf(smallProductId to 1, bigProductId to 2)
    }

    @Test
    fun `부분 취소는 남은 금액만 PG에서 취소하고 마지막에 전액 취소 상태가 된다`() {
        val orderId = orderOf(1, product(1_000) to 2)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val orderItemId = orderResultOf(orderId).units.first().orderItemId
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        fakeTossPayments.getByOrderId(attemptId)!!.status shouldBe "PARTIAL_CANCELED"
        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER)
        val payment = fakeTossPayments.getByOrderId(attemptId)!!
        payment.status shouldBe "CANCELED"
        payment.balanceAmount shouldBe 0L
    }

    @Test
    fun `커밋 실패 뒤 다른 묶음으로 다시 취소해도 같은 수량은 한 번만 환불한다`() {
        val orderId = orderOf(1, product(1_000) to 3)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val firstUnit = units(orderId).last()
        fakeTossPayments.cancel(
            paymentKey = paymentKey(attemptId),
            cancelReason = "고객 요청",
            cancelAmount = firstUnit.amountAfterDiscount,
            idempotencyKey = "cancel:${firstUnit.unitId}",
        )

        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER) shouldBe 3_000L
        fakeTossPayments.canceledAmount(attemptId) shouldBe 3_000L
    }

    @Test
    fun `같은 키로 다시 보내면 처음 저장한 금액과 사유를 그대로 쓴다`() {
        val orderId = orderOf(1, product(10_000) to 2)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val paymentKey = paymentKey(attemptId)
        val first = pgCancelHandler.record(
            key = "cancel:test",
            attemptId = attemptId,
            paymentKey = paymentKey,
            amount = 10_000,
            reason = "고객 요청",
        )
        pgCancelHandler.send(first)
        val changed = pgCancelHandler.record(
            key = "cancel:test",
            attemptId = attemptId,
            paymentKey = paymentKey,
            amount = 20_000,
            reason = "다른 사유",
        )
        pgCancelHandler.send(changed)
        fakeTossPayments.canceledAmount(attemptId) shouldBe 10_000L
        orderDatabase
            .sql("SELECT amount FROM pg_cancel_requests WHERE idempotency_key = 'cancel:test'")
            .query(Long::class.java)
            .single() shouldBe 10_000L
    }

    @Test
    fun `첫 전송 뒤 14일이 지난 취소는 다시 보내지 않고 사람 확인으로 넘긴다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val unitId = units(orderId).single().unitId
        orderDatabase
            .sql(
                """
                INSERT INTO pg_cancel_requests(idempotency_key, attempt_id, payment_key, amount, reason, requested_at)
                VALUES (?, ?, ?, 10000, '고객 요청', ?)
                """,
            ).params(
                "cancel:$unitId",
                attemptId,
                paymentKey(attemptId),
                TestClock.instant().minus(Duration.ofDays(15)).toTimestamp(),
            ).update()
        shouldThrow<CancelNeedsReviewException> {
            cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER)
        }
        fakeTossPayments.canceledAmount(attemptId) shouldBe 0L
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `취소 요청은 토스를 부르기 전에 남아 부르는 쪽이 실패해도 기록이 있다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
        )
        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER)
        orderDatabase
            .sql("SELECT COUNT(*) FROM pg_cancel_requests WHERE completed_at IS NOT NULL")
            .query(Int::class.java)
            .single() shouldBe 1
    }

    @Test
    fun `커넥션 풀보다 많은 취소가 동시에 와도 모두 끝난다`() {
        val orderIds = (1..12).map {
            val orderId = orderOf(1, product(1_000) to 1)
            pay(
                orderId = orderId,
                userId = 1,
            )
            orderId
        }
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(orderIds.size)
        val jobs = orderIds.map { orderId ->
            pool.submit<Any> {
                start.await()
                runCatching { cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER) }
                    .getOrElse { exception -> exception.toString() }
            }
        }
        start.countDown()
        jobs.map { job -> job.get(60, TimeUnit.SECONDS) } shouldBe List(orderIds.size) { 1_000L }
        pool.shutdown()
    }

    @Test
    fun `부분 취소는 취소한 수량 행 수와 안분 금액을 올리고 전부 취소하면 전체와 같다`() {
        val bigProductId = product(101)
        val smallProductId = product(1)
        val userCouponId = issued(
            templateId = template(type = "RATE", value = 50, min = 0),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, bigProductId to 3, smallProductId to 1)
        val bigItemId = units(orderId).first().orderItemId
        listedOrder(orderId).canceledUnitCount shouldBe 0
        listedOrder(orderId).canceledAmount shouldBe 0L

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(bigItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe 51L
        val partial = listedOrder(orderId)
        partial.status shouldBe "PAID"
        partial.canceledUnitCount shouldBe 1
        partial.canceledAmount shouldBe 51L

        cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER) shouldBe 101L
        val canceled = listedOrder(orderId)
        canceled.status shouldBe "CANCELED"
        canceled.canceledUnitCount shouldBe 4
        canceled.canceledAmount shouldBe 152L
        canceled.amountAfterDiscount shouldBe 152L
        canceled.lineItemCount shouldBe 2
    }

    @Test
    fun `환불액이 0인 수량도 취소한 개수에 들어가고 금액에는 0을 더한다`() {
        val bigProductId = product(1_000)
        val freeProductId = product(1)
        val userCouponId = issued(
            templateId = template(value = 1_000, min = 0),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, bigProductId to 1, freeProductId to 1)
        val orderUnits = units(orderId)
        orderUnits.map { unit -> unit.amountAfterDiscount } shouldBe listOf(1L, 0L)

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(orderUnits.last().orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe 0L

        val listed = listedOrder(orderId)
        listed.status shouldBe "PAID"
        listed.canceledUnitCount shouldBe 1
        listed.canceledAmount shouldBe 0L
        listed.amountAfterDiscount shouldBe 1L
    }

    @Test
    fun `PG가 환불한 뒤 DB가 롤백되면 카운터는 그대로이고 같은 키로 다시 취소해야 한 번만 오른다`() {
        val order = paidOrderOfTwoSkus()
        val orderId = order.orderId
        val redItemId = units(orderId).first().orderItemId
        val command = CancelOrderCommand(
            orderId = orderId,
            userId = 1,
            idempotencyKey = UUID.randomUUID().toString(),
            quantities = mapOf(redItemId to 2),
            fault = CancelFault.CUSTOMER,
        )

        cancelWithForcedRollback(command)

        fakeTossPayments.canceledAmount(order.attemptId) shouldBe 2_000L
        orderStatus(orderId) shouldBe "PAID"
        units(orderId).count { unit -> unit.canceled } shouldBe 0
        listedOrder(orderId).canceledUnitCount shouldBe 0
        listedOrder(orderId).canceledAmount shouldBe 0L
        skuStock(order.redSkuId) shouldBe 97
        skuStock(order.blueSkuId) shouldBe 99
        orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").size shouldBe 0

        cancelOrderService(command) shouldBe 2_000L
        fakeTossPayments.canceledAmount(order.attemptId) shouldBe 2_000L
        val canceledUnits = units(orderId).filter { unit -> unit.canceled }
        canceledUnits.size shouldBe 2
        listedOrder(orderId).canceledUnitCount shouldBe canceledUnits.size
        listedOrder(orderId).canceledAmount shouldBe canceledUnits.sumOf { unit -> unit.amountAfterDiscount }
        skuStock(order.redSkuId) shouldBe 99
        skuStock(order.blueSkuId) shouldBe 99
        orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").size shouldBe 1
    }

    @Test
    fun `같은 주문을 동시에 전부 취소하면 하나만 이기고 카운터는 한 번만 오른다`() {
        val orderId = orderOf(1, product(1_000) to 3)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!

        val results = concurrently(4) {
            runCatching { cancelAll(orderId = orderId, fault = CancelFault.CUSTOMER) }
        }

        results.count { result -> result.isSuccess } shouldBe 1
        results.mapNotNull { result -> result.exceptionOrNull() }.forEach { failure ->
            failure.javaClass shouldBe OrderNotCancelableException::class.java
        }
        fakeTossPayments.canceledAmount(attemptId) shouldBe 3_000L
        val listed = listedOrder(orderId)
        listed.status shouldBe "CANCELED"
        listed.canceledUnitCount shouldBe 3
        listed.canceledAmount shouldBe 3_000L
    }

    @Test
    fun `커밋된 뒤 응답만 잃어 같은 키와 같은 본문으로 다시 보내면 환불도 재고 복구도 더 하지 않고 같은 환불액을 준다`() {
        val productId = product(1_000)
        val orderId = orderOf(1, productId to 3)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val command = cancelCommand(
            orderId = orderId,
            quantities = mapOf(units(orderId).first().orderItemId to 1),
        )

        cancelOrderService(command) shouldBe 1_000L
        cancelOrderService(command) shouldBe 1_000L

        fakeTossPayments.canceledAmount(attemptId) shouldBe 1_000L
        units(orderId).count { unit -> unit.canceled } shouldBe 1
        listedOrder(orderId).canceledUnitCount shouldBe 1
        skuStock(skuOf(productId)) shouldBe 98
        orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").size shouldBe 1
    }

    @Test
    fun `전체 취소가 끝나 취소할 수 없는 주문도 같은 키와 같은 본문이면 같은 환불액을 준다`() {
        val orderId = orderOf(1, product(1_000) to 2)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val command = cancelCommand(
            orderId = orderId,
            quantities = null,
        )

        cancelOrderService(command) shouldBe 2_000L
        orderStatus(orderId) shouldBe "CANCELED"
        cancelOrderService(command) shouldBe 2_000L

        fakeTossPayments.canceledAmount(attemptId) shouldBe 2_000L
        orderEventData(orderId = orderId, type = "ORDER_CANCELED").size shouldBe 1
    }

    @Test
    fun `같은 키에 다른 본문을 보내면 거절하고 환불도 재고 복구도 더 하지 않는다`() {
        val productId = product(1_000)
        val orderId = orderOf(1, productId to 3)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val orderItemId = units(orderId).first().orderItemId
        val key = UUID.randomUUID().toString()
        cancelOrderService(
            cancelCommand(
                orderId = orderId,
                quantities = mapOf(orderItemId to 1),
                idempotencyKey = key,
            ),
        ) shouldBe 1_000L

        shouldThrow<IdempotencyKeyReusedException> {
            cancelOrderService(
                cancelCommand(
                    orderId = orderId,
                    quantities = mapOf(orderItemId to 2),
                    idempotencyKey = key,
                ),
            )
        }

        fakeTossPayments.canceledAmount(attemptId) shouldBe 1_000L
        units(orderId).count { unit -> unit.canceled } shouldBe 1
        skuStock(skuOf(productId)) shouldBe 98
    }

    @Test
    fun `대소문자가 다른 취소 멱등키로 각각 취소하고 같은 키는 이전 환불을 돌려준다`() {
        val orderId = orderOf(1, product(1_000) to 2)
        val attemptId = pay(orderId = orderId, userId = 1).attemptId!!
        val quantities = mapOf(units(orderId).first().orderItemId to 1)
        val first = cancelCommand(orderId = orderId, quantities = quantities, idempotencyKey = "CancelA")
        val second = cancelCommand(orderId = orderId, quantities = quantities, idempotencyKey = "cancela")

        cancelOrderService(first) shouldBe 1_000L
        cancelOrderService(second) shouldBe 1_000L
        cancelOrderService(first) shouldBe 1_000L

        orderStatus(orderId) shouldBe "CANCELED"
        fakeTossPayments.canceledAmount(attemptId) shouldBe 2_000L
    }

    @Test
    fun `같은 키의 동시 요청은 한 번만 환불하고 모두 같은 환불액을 받는다`() {
        val orderId = orderOf(1, product(1_000) to 3)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val command = cancelCommand(
            orderId = orderId,
            quantities = mapOf(units(orderId).first().orderItemId to 1),
        )

        val results = concurrently(4) {
            runCatching { cancelOrderService(command) }
        }

        results.map { result -> result.getOrNull() } shouldBe List(4) { 1_000L }
        fakeTossPayments.canceledAmount(attemptId) shouldBe 1_000L
        listedOrder(orderId).canceledUnitCount shouldBe 1
    }

    @Test
    fun `계획한 수량 행 하나를 다른 취소가 먼저 가져가면 나머지만 환불하지 않고 PG 호출 전에 409로 끝낸다`() {
        val redProductId = product(1_000)
        val blueProductId = product(2_000)
        val orderId = orderOf(1, redProductId to 1, blueProductId to 2)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val redItemId = units(orderId).first().orderItemId
        val blueItemId = units(orderId).last().orderItemId
        cancelBetweenPlanAndExecution(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(redItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )

        shouldThrow<OrderNotCancelableException> {
            cancelOrderService(
                CancelOrderCommand(
                    orderId = orderId,
                    userId = 1,
                    idempotencyKey = UUID.randomUUID().toString(),
                    quantities = mapOf(redItemId to 1, blueItemId to 1),
                    fault = CancelFault.CUSTOMER,
                ),
            )
        }

        fakeTossPayments.canceledAmount(attemptId) shouldBe 1_000L
        units(orderId).count { unit -> unit.canceled } shouldBe 1
        skuStock(skuOf(redProductId)) shouldBe 100
        skuStock(skuOf(blueProductId)) shouldBe 98
        listedOrder(orderId).canceledUnitCount shouldBe 1
        orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").size shouldBe 1
        unfinishedCancelRequests() shouldBe 0

        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(blueItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe 2_000L
        fakeTossPayments.canceledAmount(attemptId) shouldBe 3_000L
        skuStock(skuOf(blueProductId)) shouldBe 99
        unfinishedCancelRequests() shouldBe 0
    }

    @Test
    fun `경합에서 진 취소가 남긴 기록은 14일이 지나도 다른 단위의 정상 취소를 막지 않는다`() {
        val redProductId = product(10_000)
        val blueProductId = product(20_000)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val (orderId, _) = paidOrder(userCouponId, redProductId to 1, blueProductId to 1)
        val attemptId = orderDatabase
            .sql("SELECT id FROM payment_attempts WHERE order_id = ?")
            .param(orderId)
            .query(String::class.java)
            .single()
        val redUnit = units(orderId).first()
        val blueUnit = units(orderId).last()
        cancelBetweenPlanAndExecution(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(redUnit.orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        shouldThrow<OrderNotCancelableException> {
            cancelOrderService(
                CancelOrderCommand(
                    orderId = orderId,
                    userId = 1,
                    idempotencyKey = UUID.randomUUID().toString(),
                    quantities = mapOf(redUnit.orderItemId to 1, blueUnit.orderItemId to 1),
                    fault = CancelFault.CUSTOMER,
                ),
            )
        }
        fakeTossPayments.canceledAmount(attemptId) shouldBe redUnit.amountAfterDiscount

        TestClock.advance(PgCancelHandler.SAFE_RETRY.plusDays(1))
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(blueUnit.orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        ) shouldBe blueUnit.amountAfterDiscount

        fakeTossPayments.canceledAmount(attemptId) shouldBe redUnit.amountAfterDiscount + blueUnit.amountAfterDiscount
        skuStock(skuOf(blueProductId)) shouldBe 100
        listedOrder(orderId).canceledUnitCount shouldBe 2
        listedOrder(orderId).status shouldBe "CANCELED"
        relayAll()
        orderResultOf(orderId).couponResult shouldBe "RESTORED"
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `보내지 않은 취소 기록 정리는 다른 호출이 다시 기록했거나 끝난 행을 지우지 않는다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        val paymentKey = paymentKey(attemptId)
        listOf("cancel:fresh", "cancel:touched", "cancel:touched").forEach { key ->
            pgCancelHandler.record(
                key = key,
                attemptId = attemptId,
                paymentKey = paymentKey,
                amount = 1_000,
                reason = "고객 요청",
            )
        }
        pgCancelHandler.send(
            pgCancelHandler.record(
                key = "cancel:done",
                attemptId = attemptId,
                paymentKey = paymentKey,
                amount = 1_000,
                reason = "고객 요청",
            ),
        )

        pgCancelHandler.discardUnsent(listOf("cancel:fresh", "cancel:touched", "cancel:done"))

        orderDatabase
            .sql("SELECT idempotency_key FROM pg_cancel_requests ORDER BY idempotency_key")
            .query(String::class.java)
            .list() shouldBe listOf("cancel:done", "cancel:touched")
    }

    private fun unfinishedCancelRequests(): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM pg_cancel_requests WHERE completed_at IS NULL")
            .query(Int::class.java)
            .single()
    }

    private data class PaidTwoSkuOrder(
        val orderId: Long,
        val attemptId: String,
        val redSkuId: Long,
        val blueSkuId: Long,
    )

    private fun paidOrderOfTwoSkus(): PaidTwoSkuOrder {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, availableQuantity = 100, firstOptionValue = "빨강"),
                NewSku(price = 1_000, availableQuantity = 100, firstOptionValue = "파랑"),
            ),
            optionNames = listOf("색상"),
        )
        val (redSkuId, blueSkuId) = created.skuIds
        addCartItemService(AddCartItemCommand(userId = 1, skuId = redSkuId, quantity = 3))
        addCartItemService(AddCartItemCommand(userId = 1, skuId = blueSkuId, quantity = 1))
        val orderId = placeWholeCart(1)
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
        ).attemptId!!
        return PaidTwoSkuOrder(orderId, attemptId, redSkuId, blueSkuId)
    }

    private fun cancelWithForcedRollback(command: CancelOrderCommand) {
        orderDatabase
            .sql(
                """
                CREATE TRIGGER fail_cancel_events BEFORE INSERT ON order_outbox_events
                FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced rollback'
                """.trimIndent(),
            ).update()
        val failure = try {
            shouldThrow<RuntimeException> { cancelOrderService(command) }
        } finally {
            orderDatabase.sql("DROP TRIGGER fail_cancel_events").update()
        }
        generateSequence<Throwable>(failure) { cause -> cause.cause }
            .filterIsInstance<SQLException>()
            .any { cause -> cause.sqlState == "45000" && cause.message?.contains("forced rollback") == true } shouldBe
            true
    }

    private fun cancelBetweenPlanAndExecution(competing: CancelOrderCommand) {
        val orderRowLock = Regex("from orders .*for update", RegexOption.IGNORE_CASE)
        // 첫 잠금은 의도 기록 트랜잭션이고 두 번째 잠금이 실행 트랜잭션이라, 그 사이에 다른 취소를 끝낸다.
        SqlInterceptor.beforeNext(orderRowLock) {
            SqlInterceptor.beforeNext(orderRowLock) {
                val pool = Executors.newSingleThreadExecutor()
                try {
                    pool.submit<Long> { cancelOrderService(competing) }.get(30, TimeUnit.SECONDS)
                } finally {
                    pool.shutdown()
                }
            }
        }
    }

    private fun cancelCommand(
        orderId: Long,
        quantities: Map<Long, Int>?,
        idempotencyKey: String = UUID.randomUUID().toString(),
    ): CancelOrderCommand {
        return CancelOrderCommand(
            orderId = orderId,
            userId = 1,
            idempotencyKey = idempotencyKey,
            quantities = quantities,
            fault = CancelFault.CUSTOMER,
        )
    }

    private fun cancelAll(orderId: Long, fault: CancelFault): Long {
        return cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = null,
                fault = fault,
            ),
        )
    }
}
