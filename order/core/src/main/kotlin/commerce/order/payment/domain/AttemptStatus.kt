package commerce.order.payment.domain

/**
 * 결제 시도 상태. id = paymentAttemptId = 토스 orderId = PG 멱등키.
 *   RESERVING → READY (쿠폰 예약·금액 고정) → PAYING (confirm) → APPROVED | UNKNOWN | MANUAL_REVIEW
 *   RESERVING/READY/PAYING/UNKNOWN → RELEASING (쿠폰 해제를 보냄) → CLOSED (해제 확인)
 *   APPROVED → CANCELED (전체 취소) / APPROVED → RELEASING (확정 거절 보상)
 * 한 주문에 CLOSED가 아닌 시도가 있으면 새 시도를 열지 않습니다(51 §2).
 */
enum class AttemptStatus {
    RESERVING, READY, PAYING, UNKNOWN, APPROVED, RELEASING, CLOSED, CANCELED, MANUAL_REVIEW;

    /** PG 결론을 반영할 수 있는 상태(요청 스레드·대조·웹훅이 겹쳐도 한 번만 반영) */
    val awaitingPgResult get() = this in setOf(PAYING, UNKNOWN, MANUAL_REVIEW)

    companion object {
        /** 해제할 쿠폰이 있으면 해제 확인을 기다리고(RELEASING), 없으면 바로 닫습니다(CLOSED). */
        fun afterRelease(usageId: String?) = if (usageId == null) CLOSED else RELEASING
    }
}
