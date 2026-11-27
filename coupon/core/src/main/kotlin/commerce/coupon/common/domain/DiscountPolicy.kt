package commerce.coupon.common.domain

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
