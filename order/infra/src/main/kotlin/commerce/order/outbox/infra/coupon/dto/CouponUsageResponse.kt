package commerce.order.outbox.infra.coupon.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class CouponUsageResponse(
    val code: String? = null,
    val usageId: String? = null,
    val discountAmount: Long? = null,
    val result: String? = null,
    val compensationCouponId: Long? = null,
    val expiresAt: String? = null,
)
