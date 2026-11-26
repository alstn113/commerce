package commerce.order.domain

import java.time.Instant

/**
 * 주문 상태. 전이는 저장소의 조건부 변경으로만 일어나고(경쟁하면 한쪽만 성공), 이 표가 허용되는 전이입니다.
 *   PENDING → PAYING (confirm 직전, 만료 전일 때만)      PENDING → EXPIRED (만료 배치, 아직 PENDING일 때만)
 *   PAYING → PAID (승인) / PAYING → PENDING (카드 거절)    PAID → HOLD (쿠폰 확정 거절) → CANCELED (승인 취소)
 *   PAID → CANCELED (마지막 수량까지 취소)
 */
enum class OrderStatus { PENDING, PAYING, PAID, HOLD, CANCELED, EXPIRED }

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
}

/** 쿠폰 서비스와 같은 규칙(결정적): 예약 응답 없이도 같은 ID로 해제할 수 있습니다. */
fun usageIdOf(paymentAttemptId: String, userCouponId: Long) = "${paymentAttemptId}_$userCouponId"

enum class CancelFault { CUSTOMER, SELLER }

/** PG가 내린 결론. 애매하면 UNKNOWN(예약 유지 + 같은 키로 대조)이 안전한 쪽입니다. */
enum class PaymentOutcome { APPROVED, DECLINED, UNKNOWN }

/** 쿠폰 서비스에 보내는 명령(51 §3). seq: confirm 2, release·restore 3. */
sealed class CouponCommand(val name: String, val seq: Int) {
    data class Confirm(val discountAmount: Long) : CouponCommand("confirm", 2)
    data class Release(val reason: ReleaseReason) : CouponCommand("release", 3)
    data class Restore(val cancelCompletedAt: Instant, val fault: CancelFault) : CouponCommand("restore", 3)
}

enum class ReleaseReason { EXPIRED_UNPAID, PAYMENT_FAILED, APPROVAL_CANCELED }

/** 쿠폰 명령의 답을 사가가 쓰는 세 갈래로. */
sealed class CouponReply {
    data class Done(val result: String?, val compensationCouponId: Long?, val expiresAt: String?) : CouponReply()
    /** 확정 결과가 아직 없음(425), 일시 장애, 응답 없음: 같은 내용으로 나중에 다시 */
    data class RetryLater(val why: String) : CouponReply()
    /** 영구 거절. kind는 계약(51 §3)의 거절 종류, reason은 쿠폰 서비스의 결과 코드(예: AMOUNT_MISMATCH) */
    data class Rejected(val kind: RejectKind, val reason: String, val detail: String) : CouponReply()
}

/** 계약상 거절 종류. UNPROCESSABLE(422)은 확정에서 "주문 서비스 버그 신호"입니다(51 §3·§4-3). */
enum class RejectKind { BAD_REQUEST, NOT_FOUND, CONFLICT, UNPROCESSABLE }

/** 예약 결과 */
sealed class ReserveResult {
    data class Reserved(val usageId: String, val discountAmount: Long) : ReserveResult()
    data class Refused(val status: Int, val reason: String) : ReserveResult()
    /** 예약됐는지 모름(응답 없음·5xx) */
    object Unknown : ReserveResult()
}

object OrderEventType {
    const val PAID = "ORDER_PAID"
    const val PAYMENT_FAILED = "PAYMENT_FAILED"
    const val PARTIALLY_CANCELED = "ORDER_PARTIALLY_CANCELED"
    const val CANCELED = "ORDER_CANCELED"
    const val EXPIRED = "ORDER_EXPIRED"
    const val COUPON_COMPENSATED = "COUPON_COMPENSATED"
}

/**
 * 51 §5 부분 취소 안분. 수량별로 비례 할인액을 원 단위 내림하고, 남은 원은 소수 잔여가 큰 수량부터 1원씩(동률은 앞 수량부터).
 * 합계는 정확히 discount이고, 각 수량의 할인은 그 가격을 넘지 않습니다(내림 + 최대 1원 ≤ 올림 ≤ 가격).
 */
object DiscountAllocator {
    fun allocate(prices: List<Long>, discount: Long): List<Long> {
        val total = prices.sum()
        require(discount in 0..total) { "discount $discount > total $total" }
        if (discount == 0L) return prices.map { 0L }
        val result = prices.map { it * discount / total }.toMutableList()
        val remainder = prices.map { it * discount % total }
        var left = discount - result.sum()
        prices.indices.sortedWith(compareByDescending<Int> { remainder[it] }.thenBy { it }).forEach { i ->
            if (left > 0 && remainder[i] > 0) { result[i]++; left-- }
        }
        check(left == 0L)
        return result
    }
}

/** 재시도 간격: 1, 2, 4 … 최대 60초 */
fun backoffSeconds(attemptsSoFar: Int) = minOf(60L, 1L shl minOf(attemptsSoFar, 6))
