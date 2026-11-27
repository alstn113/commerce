package commerce.order.reconciliation.domain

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
