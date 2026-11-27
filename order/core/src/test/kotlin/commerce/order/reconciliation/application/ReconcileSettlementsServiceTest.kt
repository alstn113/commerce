package commerce.order.reconciliation.application

import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ReconcileSettlementsServiceTest : DescribeSpec({
    val day = LocalDate.parse("2026-11-25")
    val clock = Clock.fixed(Instant.parse("2026-11-26T03:00:00Z"), ZoneOffset.UTC) // 서울 11-26 12시: 11-25는 조회 가능한 날

    fun service(net: Long): Pair<ReconcileSettlementsService, ReconciliationRepository> {
        val pg = mockk<PaymentGatewayPort> { every { settlements(day) } returns emptyList() } // PG 정산 줄 없음
        val attempts = mockk<PaymentAttemptRepository>(relaxed = true) {
            every { approvedBetween(any(), any()) } returns listOf("a")
            every { canceledBetween(any(), any()) } returns listOf("a")
            every { netBetween("a", any(), any()) } returns net
        }
        val runs = mockk<ReconciliationRepository>(relaxed = true)
        return ReconcileSettlementsService(pg, attempts, runs, clock) to runs
    }

    describe("PG 정산이 비어 있을 때") {
        it("우리 순매출이 있으면 아직 준비 전으로 보고 회차를 만들지 않는다") {
            val (s, runs) = service(net = 10_000)
            s(day).single().finished shouldBe false
            verify(exactly = 0) { runs.startRun(any(), any(), any(), any()) }
        }
        it("같은 날 전액 환불돼 순매출이 0이면 빈 목록이 맞으므로 완료로 적는다") {
            val (s, runs) = service(net = 0)
            s(day).single().finished shouldBe true
            verify { runs.finishRun(any(), any(), 0, any(), any()) }
        }
    }
})
