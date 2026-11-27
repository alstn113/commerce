package commerce.coupon.usage.domain

enum class UsageStatus {
    RESERVED, CONFIRMED, CONFIRM_REJECTED, RELEASED, RESTORED, NOT_RESTORED, COMPENSATED;

    /** 끝난 사용 건. 늦게 온 reserve는 저장된 응답보다 409가 우선입니다(51 §3-3). */
    val closed get() = this in setOf(RELEASED, RESTORED, NOT_RESTORED, COMPENSATED)
}
