package commerce.order.outbox.domain

/** 쿠폰 명령의 답을 사가가 쓰는 세 갈래로. */
sealed class CouponReply {
    data class Done(val result: String?, val compensationCouponId: Long?, val expiresAt: String?) : CouponReply()
    /** 확정 결과가 아직 없음(425), 일시 장애, 응답 없음: 같은 내용으로 나중에 다시 */
    data class RetryLater(val why: String) : CouponReply()
    /** 영구 거절. kind는 계약(51 §3)의 거절 종류, reason은 쿠폰 서비스의 결과 코드(예: AMOUNT_MISMATCH) */
    data class Rejected(val kind: RejectKind, val reason: String, val detail: String) : CouponReply()
}
