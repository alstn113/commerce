package com.commerce.order.reconciliation.application

import com.commerce.order.FaultyTossPayments.Fault
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.reconciliation.application.dto.ReconcileSettlementsCommand
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class ReconcileSettlementsServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var reconcileSettlementsService: ReconcileSettlementsService

    private val today: LocalDate
        get() {
            return LocalDate.ofInstant(TestClock.instant(), ZoneId.of("Asia/Seoul"))
        }

    @Test
    fun `어제 승인과 부분 취소는 정산 순매출과 같고 지급액은 금액에서 수수료를 뺀 값이다`() {
        val day = today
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
        TestClock.advance(Duration.ofDays(1))
        val result = reconcileSettlementsService(ReconcileSettlementsCommand(day)).single()
        result.mismatched shouldBe 0
        result.amount shouldBe 10_000L
        result.payOut shouldBe result.amount - result.fees
    }

    @Test
    fun `PG에서만 취소된 날은 정산이 우리 순매출과 달라 불일치로 남긴다`() {
        val day = today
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
        TestClock.advance(Duration.ofDays(1))
        reconcileSettlementsService(ReconcileSettlementsCommand(day)).single().mismatched shouldBe 1
        orderDatabase
            .sql("SELECT issue FROM reconciliation_items")
            .query(String::class.java)
            .single() shouldBe "SETTLEMENT_MISMATCH"
    }

    @Test
    fun `PG에서만 승인된 결제는 결제 원장 순액 0원과 달라 불일치로 남긴다`() {
        val day = today
        val orderId = orderOf(1, product(10_000) to 1)
        fakeTossPayments.inject(Fault.TIMEOUT_AFTER_APPROVE)
        val paid = pay(
            orderId = orderId,
            userId = 1,
        )
        TestClock.advance(Duration.ofDays(1))
        reconcileSettlementsService(ReconcileSettlementsCommand(day)).single().mismatched shouldBe 1
        orderDatabase
            .sql("SELECT attempt_id, issue, internal_snapshot, pg_snapshot FROM reconciliation_items")
            .query { resultSet, _ ->
                listOf(
                    resultSet.getString("attempt_id"),
                    resultSet.getString("issue"),
                    resultSet.getString("internal_snapshot"),
                    resultSet.getString("pg_snapshot"),
                )
            }.single() shouldBe listOf(paid.attemptId, "SETTLEMENT_MISMATCH", "0", "10000")
    }

    @Test
    fun `최근 31일 중 끝나지 않은 날을 모두 보고 다음 실행은 남은 날이 없다`() {
        reconcileSettlementsService(ReconcileSettlementsCommand(today.minusDays(4)))
        reconcileSettlementsService().size shouldBe 30
        reconcileSettlementsService() shouldBe emptyList()
    }

    @Test
    fun `PG 정산이 아직 준비되지 않은 날은 완료로 적지 않아 다음 실행이 다시 본다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
        )
        val result = reconcileSettlementsService(ReconcileSettlementsCommand(today)).single()
        result.finished shouldBe false
        orderDatabase
            .sql("SELECT COUNT(*) FROM reconciliation_runs WHERE kind = 'SETTLEMENT'")
            .query(Int::class.java)
            .single() shouldBe 0
        TestClock.advance(Duration.ofDays(1))
        reconcileSettlementsService().single { it.checked > 0 }.finished shouldBe true
    }

    @Test
    fun `같은 날 전액 환불한 날도 당일에는 완료로 적지 않고 다음 날 자동 실행이 대사한다`() {
        val orderId = orderOf(1, product(10_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
        )
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                idempotencyKey = UUID.randomUUID().toString(),
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )
        reconcileSettlementsService(ReconcileSettlementsCommand(today)).single().finished shouldBe false
        orderDatabase
            .sql("SELECT COUNT(*) FROM reconciliation_runs WHERE kind = 'SETTLEMENT'")
            .query(Int::class.java)
            .single() shouldBe 0
        TestClock.advance(Duration.ofDays(1))
        val result = reconcileSettlementsService().single { it.checked > 0 }
        result.finished shouldBe true
        result.mismatched shouldBe 0
    }
}
