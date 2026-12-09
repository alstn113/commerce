package com.commerce.order.reconciliation.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import com.commerce.order.reconciliation.application.dto.ReconcileTransactionsCommand
import com.commerce.order.reconciliation.application.dto.TransactionReconciliationResult
import com.commerce.order.reconciliation.domain.ReconciliationIssue
import com.commerce.order.toTimestamp
import com.commerce.support.LogCapture
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.util.UUID

class ReconcileTransactionsServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var reconcileTransactionsService: ReconcileTransactionsService

    private fun reconcile(): TransactionReconciliationResult {
        return reconcileTransactionsService(
            ReconcileTransactionsCommand(
                from = TestClock.instant().minus(Duration.ofHours(2)),
                to = TestClock.instant().plusSeconds(1),
            ),
        )
    }

    private fun items(): List<String?> {
        return orderDatabase
            .sql("SELECT issue FROM reconciliation_items ORDER BY id")
            .query(String::class.java)
            .list()
    }

    @Test
    fun `승인과 부분 취소가 양쪽에 똑같으면 아무것도 기록하지 않는다`() {
        val orderId = orderOf(1, product(10_000) to 2)
        pay(
            orderId = orderId,
            userId = 1,
        )
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(units(orderId).first().orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        val result = reconcile()
        result.checked shouldBe 1
        result.issues shouldBe emptyMap()
        items() shouldBe emptyList()
    }

    @Test
    fun `우리가 포기한 주문에 PG 승인이 있으면 망취소하고 다시 돌려도 한 번만 취소한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = null,
            ),
        )
        widget(prepared)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        fakeTossPayments.forceApprove(prepared.attemptId!!)

        reconcile().issues shouldBe mapOf(ReconciliationIssue.NET_CANCEL to 1)
        fakeTossPayments.canceledAmount(prepared.attemptId!!) shouldBe 20_000L
        reconcile()
        fakeTossPayments.canceledAmount(prepared.attemptId!!) shouldBe 20_000L
        orderStatus(orderId) shouldBe "EXPIRED"
    }

    @Test
    fun `우리만 승인으로 기록한 결제는 사람 확인으로 남긴다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = null,
            ),
        )
        orderDatabase
            .sql(
                """
                UPDATE payment_attempts SET status = 'APPROVED', approved_at = ?, amount = 20000
                WHERE id = ?
                """,
            ).params(TestClock.instant().toTimestamp(), prepared.attemptId!!)
            .update()
        reconcile().issues shouldBe mapOf(ReconciliationIssue.MISSING_AT_PG to 1)
        orderDatabase
            .sql("SELECT action FROM reconciliation_items")
            .query(String::class.java)
            .single() shouldBe "사람 확인"
    }

    @Test
    fun `PG에서만 취소된 금액은 취소 누계 불일치로 잡는다`() {
        val orderId = orderOf(1, product(10_000) to 2)
        val paid = pay(
            orderId = orderId,
            userId = 1,
        )
        fakeTossPayments.cancel(
            paymentKey = paymentKey(paid.attemptId!!),
            cancelReason = "고객 요청",
            cancelAmount = 10_000,
            idempotencyKey = "cancel:x",
        )
        LogCapture(ReconcileTransactionsService::class.java).use { logCapture ->
            reconcile().issues shouldBe mapOf(ReconciliationIssue.CANCEL_MISMATCH to 1)

            logCapture.errors shouldBe listOf("ALERT reconcile CANCEL_MISMATCH ${paid.attemptId}")
            logCapture.errors.single() shouldNotContain paymentKey(paid.attemptId!!)
        }
    }

    @Test
    fun `승인 시각 도입 전에 승인된 결제를 나중에 부분 취소해도 망취소하지 않는다`() {
        val orderId = orderOf(1, product(10_000) to 2)
        val paid = pay(
            orderId = orderId,
            userId = 1,
        )
        orderDatabase
            .sql("UPDATE payment_attempts SET approved_at = NULL WHERE id = ?")
            .param(paid.attemptId)
            .update()
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = mapOf(units(orderId).first().orderItemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        reconcile().issues shouldBe emptyMap()
        fakeTossPayments.canceledAmount(paid.attemptId!!) shouldBe 10_000L
        orderEventData(orderId = orderId, type = "ORDER_PARTIALLY_CANCELED").single().get("paidAt").isNull shouldBe true
    }

    @Test
    fun `망취소한 결제는 다음 회차에 다시 경보하지 않는다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = null,
            ),
        )
        widget(prepared)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        fakeTossPayments.forceApprove(prepared.attemptId!!)
        reconcile().issues shouldBe mapOf(ReconciliationIssue.NET_CANCEL to 1)
        reconcile().issues shouldBe emptyMap()
        items().size shouldBe 1
    }

    @Test
    fun `일치하는 승인은 PG 거래 목록으로 확인하고 건마다 조회하지 않는다`() {
        repeat(3) {
            pay(
                orderId = orderOf(1, product(10_000) to 1),
                userId = 1,
            )
        }
        fakeTossPayments.lookups.set(0)
        reconcile().issues shouldBe emptyMap()
        fakeTossPayments.lookups.get() shouldBe 0
    }

    @Test
    fun `앞 회차가 밀려 오래전에 끝났으면 그 끝보다 2시간 앞부터 이어서 본다`() {
        val stale = TestClock.instant().minus(Duration.ofHours(5))
        orderDatabase
            .sql(
                """
                INSERT INTO reconciliation_runs(kind, window_from, window_to, started_at, finished_at)
                VALUES ('TRANSACTION', ?, ?, ?, ?)
                """,
            ).params(
                stale.minus(Duration.ofHours(2)).toTimestamp(),
                stale.toTimestamp(),
                stale.toTimestamp(),
                stale.toTimestamp(),
            ).update()
        reconcileTransactionsService()
        orderDatabase
            .sql("SELECT window_from FROM reconciliation_runs ORDER BY id DESC LIMIT 1")
            .query { resultSet, _ -> resultSet.getTimestamp(1).toInstant() }
            .single() shouldBe stale.minus(Duration.ofHours(2))
    }

    @Test
    fun `첫 회차의 PG 조회가 실패하면 두 시간 넘게 중단돼도 빠진 승인을 다시 처리한다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = null,
            ),
        )
        widget(prepared)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        val attemptId = checkNotNull(prepared.attemptId)
        fakeTossPayments.forceApprove(attemptId)
        TestClock.advance(Duration.ofSeconds(1))
        fakeTossPayments.lookupDown = true
        reconcileTransactionsService().checked shouldBe 1
        orderDatabase
            .sql("SELECT COUNT(*) FROM reconciliation_runs WHERE finished_at IS NOT NULL")
            .query(Int::class.java)
            .single() shouldBe 0

        TestClock.advance(Duration.ofHours(3))
        fakeTossPayments.lookupDown = false
        reconcileTransactionsService().issues shouldBe mapOf(ReconciliationIssue.NET_CANCEL to 1)
        fakeTossPayments.canceledAmount(attemptId) shouldBe 10_000L
    }

    @Test
    fun `밀리지 않았으면 최근 2시간을 본다`() {
        reconcileTransactionsService()
        orderDatabase
            .sql("SELECT window_from FROM reconciliation_runs ORDER BY id DESC LIMIT 1")
            .query { resultSet, _ -> resultSet.getTimestamp(1).toInstant() }
            .single() shouldBe TestClock.instant().minus(Duration.ofHours(2))
    }
}
