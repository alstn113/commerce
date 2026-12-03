package com.commerce.order.reconciliation.domain.service

import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.payment.domain.InternalPayment
import com.commerce.order.payment.domain.PgPayment
import com.commerce.order.reconciliation.domain.ReconciliationIssue
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

class ReconciliationTest :
    DescribeSpec({
        val approvedAt = Instant.parse("2026-11-26T03:00:00Z")

        fun internalPayment(
            status: AttemptStatus,
            approved: Boolean = false,
            amount: Long? = 17_000,
            canceled: Long = 0,
        ): InternalPayment {
            val recordedApprovedAt = if (approved) {
                approvedAt
            } else {
                null
            }
            return InternalPayment(
                attemptId = "a1",
                status = status,
                approvedAt = recordedApprovedAt,
                amount = amount,
                canceledAmount = canceled,
            )
        }

        fun pg(status: PgPayment.Status, total: Long = 17_000, canceled: Long = 0): PgPayment {
            return PgPayment(
                paymentKey = "pk",
                status = status,
                totalAmount = total,
                canceledAmount = canceled,
            )
        }

        fun compare(internalPayment: InternalPayment?, pgPayment: PgPayment?): ReconciliationIssue? {
            return Reconciliation.compare(
                internalPayment = internalPayment,
                pgPayment = pgPayment,
            )
        }

        fun needsDetail(internalPayment: InternalPayment?, pgApprovedAmount: Long?, requiresDetail: Boolean): Boolean {
            return Reconciliation.needsDetail(
                internalPayment = internalPayment,
                pgApprovedAmount = pgApprovedAmount,
                requiresDetail = requiresDetail,
            )
        }

        describe("PG는 승인") {
            it("우리가 결론을 기다리는 중이면 승인을 반영한다") {
                listOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN, AttemptStatus.MANUAL_REVIEW).forEach { status ->
                    compare(internalPayment(status), pg(PgPayment.Status.APPROVED)) shouldBe
                        ReconciliationIssue.APPLY_APPROVAL
                }
            }
            it("늦은 승인도 총액이 다르거나 취소액이 있으면 불일치로 남긴다") {
                val pending = internalPayment(AttemptStatus.MANUAL_REVIEW)
                compare(pending, pg(PgPayment.Status.APPROVED, total = 15_000)) shouldBe
                    ReconciliationIssue.AMOUNT_MISMATCH
                listOf(8_500L, 17_000L).forEach { canceled ->
                    compare(pending, pg(PgPayment.Status.CANCELED, canceled = canceled)) shouldBe
                        ReconciliationIssue.CANCEL_MISMATCH
                }
            }
            it("우리가 이미 포기한 시도면 망취소한다") {
                listOf(AttemptStatus.RESERVING, AttemptStatus.READY, AttemptStatus.RELEASING, AttemptStatus.CLOSED)
                    .forEach { status ->
                        compare(internalPayment(status), pg(PgPayment.Status.APPROVED)) shouldBe
                            ReconciliationIssue.NET_CANCEL
                    }
            }
            it("우리 장부에 없으면 사람에게 넘긴다") {
                compare(null, pg(PgPayment.Status.APPROVED)) shouldBe ReconciliationIssue.UNKNOWN_PAYMENT
            }
            it("승인 시각이 비어 있어도 상태가 승인이면 망취소하지 않는다(시각 도입 전 데이터)") {
                compare(internalPayment(AttemptStatus.APPROVED), pg(PgPayment.Status.APPROVED)) shouldBe null
                compare(
                    internalPayment(AttemptStatus.CANCELED, canceled = 17_000),
                    pg(PgPayment.Status.CANCELED, canceled = 17_000),
                ) shouldBe null
            }
            it("이미 전액 취소된 PG 결제는 다시 망취소하거나 경보하지 않는다") {
                compare(
                    internalPayment(AttemptStatus.CLOSED),
                    pg(PgPayment.Status.CANCELED, canceled = 17_000),
                ) shouldBe null
            }
        }

        describe("우리는 승인") {
            it("PG에 승인이 없으면 가장 심각한 불일치로 본다") {
                listOf(null, pg(PgPayment.Status.DECLINED), pg(PgPayment.Status.PENDING)).forEach { pgPayment ->
                    compare(internalPayment(AttemptStatus.APPROVED, approved = true), pgPayment) shouldBe
                        ReconciliationIssue.MISSING_AT_PG
                }
            }
            it("금액과 취소 누계가 같으면 일치, 다르면 각각 불일치다") {
                compare(
                    internalPayment(
                        status = AttemptStatus.CANCELED,
                        approved = true,
                        canceled = 17_000,
                    ),
                    pg(PgPayment.Status.CANCELED, canceled = 17_000),
                ) shouldBe null
                compare(
                    internalPayment(
                        status = AttemptStatus.APPROVED,
                        approved = true,
                        amount = 16_000,
                    ),
                    pg(PgPayment.Status.APPROVED),
                ) shouldBe ReconciliationIssue.AMOUNT_MISMATCH
                compare(
                    internalPayment(AttemptStatus.APPROVED, approved = true),
                    pg(PgPayment.Status.CANCELED, canceled = 8_500),
                ) shouldBe ReconciliationIssue.CANCEL_MISMATCH
            }
        }

        it("양쪽 모두 승인이 없으면 일치다") {
            compare(internalPayment(AttemptStatus.CLOSED), pg(PgPayment.Status.DECLINED)) shouldBe null
            compare(internalPayment(AttemptStatus.CLOSED), null) shouldBe null
        }

        describe("건마다 PG를 조회해야 하나") {
            it("PG 승인과 우리 승인 금액이 같고 취소가 없으면 조회하지 않는다") {
                needsDetail(
                    internalPayment = internalPayment(AttemptStatus.APPROVED, approved = true),
                    pgApprovedAmount = 17_000,
                    requiresDetail = false,
                ) shouldBe false
            }
            it("취소가 있으면 누계를 봐야 하므로 조회한다") {
                needsDetail(
                    internalPayment = internalPayment(AttemptStatus.APPROVED, approved = true),
                    pgApprovedAmount = 17_000,
                    requiresDetail = true,
                ) shouldBe true
            }
            it("PG 목록에 승인이 없거나, 우리가 승인 전이거나, 금액이 다르면 조회한다") {
                needsDetail(
                    internalPayment = internalPayment(AttemptStatus.APPROVED, approved = true),
                    pgApprovedAmount = null,
                    requiresDetail = false,
                ) shouldBe true
                needsDetail(
                    internalPayment = internalPayment(AttemptStatus.PAYING),
                    pgApprovedAmount = 17_000,
                    requiresDetail = false,
                ) shouldBe true
                needsDetail(
                    internalPayment = null,
                    pgApprovedAmount = 17_000,
                    requiresDetail = false,
                ) shouldBe true
                needsDetail(
                    internalPayment = internalPayment(
                        status = AttemptStatus.APPROVED,
                        approved = true,
                        amount = 16_000,
                    ),
                    pgApprovedAmount = 17_000,
                    requiresDetail = false,
                ) shouldBe true
            }
        }
    })
