package commerce.order.infra.coupon.dto

data class CouponResponse(val status: Int, val body: Map<String, Any?>) {
    val ok get() = status == 200
}
