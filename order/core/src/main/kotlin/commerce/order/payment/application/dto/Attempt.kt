package commerce.order.payment.application.dto

import commerce.order.payment.domain.AttemptStatus

data class Attempt(val id: String, val orderId: Long, val status: AttemptStatus, val userCouponId: Long?, val usageId: String?, val discount: Long, val amount: Long?)
