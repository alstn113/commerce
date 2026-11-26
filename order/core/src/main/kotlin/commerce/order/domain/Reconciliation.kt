package commerce.order.domain

import java.time.Instant

/** PG 쪽 결제 한 건의 누적 상태(조회 API). outcome: 승인됐었음 / 최종 실패 / null(아직 승인 전·없음) */
data class PgPayment(val paymentKey: String, val outcome: PaymentOutcome?, val totalAmount: Long, val canceledAmount: Long)

/** PG 거래 하나(승인 또는 취소). 거래 대사의 후보를 찾는 데 씁니다. */
data class PgTransaction(val attemptId: String, val kind: Kind, val amount: Long, val at: Instant) {
    enum class Kind { APPROVE, CANCEL }
}

/** PG 정산 한 줄. 취소는 음수. */
data class PgSettlement(val attemptId: String, val amount: Long, val fees: Long, val payOut: Long)

/** 우리 장부의 결제 시도 한 건. approvedAt이 있으면 "우리가 승인을 기록함". */
data class OurPayment(val attemptId: String, val status: AttemptStatus, val approvedAt: Instant?, val amount: Long?, val canceledAmount: Long)

enum class ReconIssue {
    /** PG는 승인, 우리는 결론 대기 중 → 승인 반영(자동) */
    APPLY_APPROVAL,
    /** PG는 승인, 우리는 이미 포기(만료·해제) → 망취소(자동) */
    NET_CANCEL,
    /** PG에만 있는 결제 → 사람 */
    UNKNOWN_PAYMENT,
    /** 우리는 승인, PG는 승인 없음 → 사람(가장 심각) */
    MISSING_AT_PG,
    AMOUNT_MISMATCH,
    /** 취소 누계가 다름(PG 취소 뒤 우리 커밋 실패 등) → 사람 */
    CANCEL_MISMATCH,
    SETTLEMENT_MISMATCH,
    /** 정산 줄 안에서 지급액 ≠ 금액 − 수수료 */
    PAYOUT_INCONSISTENT,
}

/** 거래 대사 판단. DB·PG를 모르는 순수 함수라 표를 단위 테스트로 확인합니다. null = 일치. */
object Reconciliation {
    // 승인 시각이 비어 있어도 상태가 승인이면 승인으로 봅니다(시각을 채우기 전 데이터에 망취소가 나가지 않게).
    private fun approvedByUs(ours: OurPayment?) = ours != null && (ours.approvedAt != null || ours.status in setOf(AttemptStatus.APPROVED, AttemptStatus.CANCELED))

    /**
     * PG 누적 상태를 한 건씩 조회해야 하나. 구간의 PG 거래 목록만으로 "일치"가 확실한 건은 조회하지 않습니다:
     * PG가 이 구간에 승인했고, 우리도 승인으로 같은 금액을 기록했고, 양쪽 다 이 구간에 취소가 없을 때.
     * 취소가 있으면 누계를 봐야 하므로 조회합니다(취소는 승인보다 훨씬 적음).
     */
    fun needsDetail(ours: OurPayment?, pgApprovedAmount: Long?, hadCancel: Boolean): Boolean =
        hadCancel || pgApprovedAmount == null || !approvedByUs(ours) || ours!!.amount != pgApprovedAmount

    fun compare(ours: OurPayment?, pg: PgPayment?): ReconIssue? {
        val pgApproved = pg?.outcome == PaymentOutcome.APPROVED
        val oursApproved = approvedByUs(ours)
        return when {
            // 이미 전액 취소된 PG 결제(망취소 끝남 등)는 우리가 승인을 기록하지 않았어도 더 할 일이 없음
            pgApproved && !oursApproved && pg!!.canceledAmount >= pg.totalAmount -> null
            pgApproved && ours == null -> ReconIssue.UNKNOWN_PAYMENT
            pgApproved && !oursApproved -> if (ours!!.status.awaitingPgResult) ReconIssue.APPLY_APPROVAL else ReconIssue.NET_CANCEL
            oursApproved && !pgApproved -> ReconIssue.MISSING_AT_PG
            !pgApproved -> null // 양쪽 다 승인 없음
            ours!!.amount != pg!!.totalAmount -> ReconIssue.AMOUNT_MISMATCH
            ours.canceledAmount != pg.canceledAmount -> ReconIssue.CANCEL_MISMATCH
            else -> null
        }
    }
}
