package commerce.order.application.dto

import commerce.order.domain.AttemptStatus

data class Attempt(val id: String, val orderId: Long, val status: AttemptStatus, val userCouponId: Long?, val usageId: String?, val discount: Long, val amount: Long?)
