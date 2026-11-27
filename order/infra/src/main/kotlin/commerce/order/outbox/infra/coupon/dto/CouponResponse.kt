package commerce.order.outbox.infra.coupon.dto

data class CouponResponse(
    val status: Int,
    val body: Map<String, Any?>,
) {
    val isOk: Boolean
        get() {
            return status == OK
        }

    companion object {
        const val OK = 200
    }
}
