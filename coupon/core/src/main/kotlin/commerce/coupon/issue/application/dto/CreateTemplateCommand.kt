package commerce.coupon.issue.application.dto

data class CreateTemplateCommand(
    val name: String, val discountType: String, val discountValue: Long, val maxDiscount: Long? = null,
    val minOrderAmount: Long, val maxIssueCount: Int, val validDays: Int,
    /** 선착순 이벤트 쿠폰이면 true: 응모(Redis) → 큐 → 발급 */
    val firstCome: Boolean = false,
    /** 선착순에 대기열(입장 제한)을 둘지: 토스급 유입처럼 응모 API를 바로 열면 Redis 키 하나가 못 받을 때 */
    val waitingRoom: Boolean = false,
)
