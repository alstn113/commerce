package commerce.coupon.application

import java.time.Instant

// 51 §3 처리 규칙. 모든 명령은 한 트랜잭션에서
// ① 사용 건 잠금 → ② 같은 순번 기록이 있으면 지문 비교(저장된 응답 / 422) → ③ 쿠폰 행 조건부 변경 + 사용 건 + 명령 기록 커밋.
// 잠금 순서는 어디서나 "사용 건 → 쿠폰"(반대로 잡는 곳이 있으면 데드락).

data class ReserveCommand(val orderId: Long, val paymentAttemptId: String, val userId: Long, val finalOrderAmount: Long)
data class ConfirmCommand(val discountAmount: Long, val seq: Int)
data class ReleaseCommand(val reason: String, val seq: Int)
data class RestoreCommand(val cancelCompletedAt: Instant, val fault: String, val seq: Int)
