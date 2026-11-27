package com.daon.commerce.order.reconciliation.application

import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import com.daon.commerce.order.reconciliation.application.dto.ReconcileSettlementsCommand
import com.daon.commerce.order.reconciliation.application.port.ReconciliationRepository
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ReconcileSettlementsServiceTest :
    DescribeSpec({
        val day = LocalDate.parse("2026-11-25")
        val clock = Clock.fixed(Instant.parse("2026-11-26T03:00:00Z"), ZoneOffset.UTC)

        fun service(net: Long): Pair<ReconcileSettlementsService, ReconciliationRepository> {
            val paymentGatewayPort = mockk<PaymentGatewayPort> {
                every { settlements(day) } returns emptyList()
            }
            val paymentAttemptRepository = mockk<PaymentAttemptRepository>(relaxed = true) {
                every { findApprovedBetween(from = any(), to = any()) } returns listOf("a")
                every { findCanceledBetween(from = any(), to = any()) } returns listOf("a")
                every { netBetween(id = "a", from = any(), to = any()) } returns net
            }
            val reconciliationRepository = mockk<ReconciliationRepository>(relaxed = true)
            val service = ReconcileSettlementsService(
                paymentGatewayPort = paymentGatewayPort,
                paymentAttemptRepository = paymentAttemptRepository,
                reconciliationRepository = reconciliationRepository,
                clock = clock,
            )
            return service to reconciliationRepository
        }

        describe("PG 정산이 비어 있을 때") {
            it("우리 순매출이 있으면 아직 준비 전으로 보고 회차를 만들지 않는다") {
                val (service, reconciliationRepository) = service(net = 10_000)
                service(ReconcileSettlementsCommand(day)).single().finished shouldBe false
                verify(exactly = 0) {
                    reconciliationRepository.startRun(
                        kind = any(),
                        from = any(),
                        to = any(),
                        now = any(),
                    )
                }
            }
            it("같은 날 전액 환불돼 순매출이 0이면 빈 목록이 맞으므로 완료로 적는다") {
                val (service, reconciliationRepository) = service(net = 0)
                service(ReconcileSettlementsCommand(day)).single().finished shouldBe true
                verify {
                    reconciliationRepository.finishRun(
                        runId = any(),
                        checked = any(),
                        mismatched = 0,
                        summary = any(),
                        now = any(),
                    )
                }
            }
        }
    })
