package commerce.order.reconciliation.domain.service

import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.PaymentOutcome
import commerce.order.payment.domain.PgPayment
import commerce.order.reconciliation.domain.OurPayment
import commerce.order.reconciliation.domain.ReconIssue
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Instant

/** 거래 대사 판단 표. */
class ReconciliationTest : DescribeSpec({
    val t = Instant.parse("2026-11-26T03:00:00Z")
    fun ours(status: AttemptStatus, approved: Boolean = false, amount: Long? = 17_000, canceled: Long = 0) =
        OurPayment("a1", status, if (approved) t else null, amount, canceled)
    fun pg(outcome: PaymentOutcome?, total: Long = 17_000, canceled: Long = 0) = PgPayment("pk", outcome, total, canceled)

    describe("PG는 승인") {
        it("우리가 결론을 기다리는 중이면 승인을 반영한다") {
            listOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN, AttemptStatus.MANUAL_REVIEW).forEach {
                Reconciliation.compare(ours(it), pg(PaymentOutcome.APPROVED)) shouldBe ReconIssue.APPLY_APPROVAL
            }
        }
        it("우리가 이미 포기한 시도면 망취소한다") {
            listOf(AttemptStatus.RESERVING, AttemptStatus.READY, AttemptStatus.RELEASING, AttemptStatus.CLOSED).forEach {
                Reconciliation.compare(ours(it), pg(PaymentOutcome.APPROVED)) shouldBe ReconIssue.NET_CANCEL
            }
        }
        it("우리 장부에 없으면 사람에게 넘긴다") { Reconciliation.compare(null, pg(PaymentOutcome.APPROVED)) shouldBe ReconIssue.UNKNOWN_PAYMENT }
        it("승인 시각이 비어 있어도 상태가 승인이면 망취소하지 않는다(시각 도입 전 데이터)") {
            Reconciliation.compare(ours(AttemptStatus.APPROVED), pg(PaymentOutcome.APPROVED)) shouldBe null
            Reconciliation.compare(ours(AttemptStatus.CANCELED, canceled = 17_000), pg(PaymentOutcome.APPROVED, canceled = 17_000)) shouldBe null
        }
        it("이미 전액 취소된 PG 결제는 다시 망취소하거나 경보하지 않는다") {
            Reconciliation.compare(ours(AttemptStatus.CLOSED), pg(PaymentOutcome.APPROVED, canceled = 17_000)) shouldBe null
        }
    }

    describe("우리는 승인") {
        it("PG에 승인이 없으면 가장 심각한 불일치로 본다") {
            listOf(null, pg(PaymentOutcome.DECLINED), pg(null)).forEach {
                Reconciliation.compare(ours(AttemptStatus.APPROVED, approved = true), it) shouldBe ReconIssue.MISSING_AT_PG
            }
        }
        it("금액과 취소 누계가 같으면 일치, 다르면 각각 불일치다") {
            Reconciliation.compare(ours(AttemptStatus.CANCELED, true, canceled = 17_000), pg(PaymentOutcome.APPROVED, canceled = 17_000)) shouldBe null
            Reconciliation.compare(ours(AttemptStatus.APPROVED, true, amount = 16_000), pg(PaymentOutcome.APPROVED)) shouldBe ReconIssue.AMOUNT_MISMATCH
            Reconciliation.compare(ours(AttemptStatus.APPROVED, true), pg(PaymentOutcome.APPROVED, canceled = 8_500)) shouldBe ReconIssue.CANCEL_MISMATCH
        }
    }

    it("양쪽 모두 승인이 없으면 일치다") {
        Reconciliation.compare(ours(AttemptStatus.CLOSED), pg(PaymentOutcome.DECLINED)) shouldBe null
        Reconciliation.compare(ours(AttemptStatus.CLOSED), null) shouldBe null
    }

    describe("건마다 PG를 조회해야 하나") {
        it("PG 승인과 우리 승인 금액이 같고 취소가 없으면 조회하지 않는다") {
            Reconciliation.needsDetail(ours(AttemptStatus.APPROVED, approved = true), 17_000, hadCancel = false) shouldBe false
        }
        it("취소가 있으면 누계를 봐야 하므로 조회한다") {
            Reconciliation.needsDetail(ours(AttemptStatus.APPROVED, approved = true), 17_000, hadCancel = true) shouldBe true
        }
        it("PG 목록에 승인이 없거나, 우리가 승인 전이거나, 금액이 다르면 조회한다") {
            Reconciliation.needsDetail(ours(AttemptStatus.APPROVED, approved = true), null, false) shouldBe true
            Reconciliation.needsDetail(ours(AttemptStatus.PAYING), 17_000, false) shouldBe true
            Reconciliation.needsDetail(null, 17_000, false) shouldBe true
            Reconciliation.needsDetail(ours(AttemptStatus.APPROVED, approved = true, amount = 16_000), 17_000, false) shouldBe true
        }
    }
})
