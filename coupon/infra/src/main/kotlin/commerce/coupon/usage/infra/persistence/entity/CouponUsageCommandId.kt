package commerce.coupon.usage.infra.persistence.entity

import java.io.Serializable

data class CouponUsageCommandId(val usageId: String = "", val seq: Int = 0) : Serializable
