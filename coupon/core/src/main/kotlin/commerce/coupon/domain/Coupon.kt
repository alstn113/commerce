package commerce.coupon.domain

import java.time.Duration
import java.time.Instant

/** 할인 규칙. 조건 검증과 할인액 계산은 예약 때 최종 금액으로 한 번(51 §4-1). */
data class DiscountPolicy(val type: String, val value: Long, val maxDiscount: Long?, val minOrderAmount: Long) {
    init {
        require(type in setOf("FIXED", "RATE")) { "discountType" }
        require(value > 0 && (type == "FIXED" || value <= 100)) { "discountValue" } // 정률은 1~100%
        require(maxDiscount == null || maxDiscount > 0) { "maxDiscount" }
        require(minOrderAmount >= 0) { "minOrderAmount" }
    }

    fun meetsMinimum(amount: Long) = amount >= minOrderAmount

    /** 어떤 쿠폰도 주문 금액을 넘게 깎지 않습니다(넘으면 결제 금액이 음수). */
    fun discountFor(amount: Long): Long =
        minOf(amount, if (type == "FIXED") value else minOf(amount * value / 100, maxDiscount ?: Long.MAX_VALUE))
}

/** @param firstCome 선착순 이벤트 쿠폰: 동기 발급 대신 응모(Redis 판정) → 큐 → 발급 */
data class CouponTemplate(val id: Long, val policy: DiscountPolicy, val maxIssueCount: Int, val validDays: Int, val firstCome: Boolean = false) {
    fun expiresAt(issuedAt: Instant): Instant = issuedAt.plus(Duration.ofDays(validDays.toLong()))
}

/** 1인 1장 업무 키. 보상 쿠폰은 키가 없습니다(51 §2). */
fun issueKeyOf(userId: Long, templateId: Long) = "$userId:$templateId"

enum class UserCouponStatus { ISSUED, RESERVED, USED }

/** EXPIRED는 저장하지 않고 읽을 때 판정합니다(만료 배치 없이도 상태가 틀리지 않게). */
fun displayStatus(status: UserCouponStatus, expiresAt: Instant, now: Instant): String =
    if (status == UserCouponStatus.ISSUED && !expiresAt.isAfter(now)) "EXPIRED" else status.name

/** 보상 쿠폰 만료: 보상일 + 7일(51 §2). */
val COMPENSATION_VALIDITY: Duration = Duration.ofDays(7)
