package commerce.order.outbox.infra.coupon.dto

data class CouponResponse(val status: Int, val body: Map<String, Any?>) {
    val ok get() = status == 200
}
