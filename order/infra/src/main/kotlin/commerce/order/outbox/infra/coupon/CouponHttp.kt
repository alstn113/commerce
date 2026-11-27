package commerce.order.outbox.infra.coupon

import commerce.order.outbox.infra.coupon.dto.CouponResponse

interface CouponHttp {
    fun post(
        path: String,
        body: Map<String, Any?>,
    ): CouponResponse

    fun get(path: String): CouponResponse
}
