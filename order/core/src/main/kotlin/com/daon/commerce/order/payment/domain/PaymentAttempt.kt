package com.daon.commerce.order.payment.domain

data class PaymentAttempt(
    val id: String,
    val orderId: Long,
    val status: AttemptStatus,
    val userCouponId: Long?,
    val usageId: String?,
    val discount: Long,
    val amount: Long?,
) {
    val isReady: Boolean
        get() {
            return status == AttemptStatus.READY
        }

    fun reusableFor(userCouponId: Long?): Boolean {
        return isReady && this.userCouponId == userCouponId
    }

    fun amountMatches(requested: Long): Boolean {
        return amount == requested
    }
}
