package com.commerce.order.payment.presentation.api.dto

import com.commerce.order.payment.application.dto.PreparePaymentCommand

data class PreparePaymentRequest(val userCouponId: Long? = null) {
    fun toCommand(orderId: Long, userId: Long): PreparePaymentCommand {
        return PreparePaymentCommand(
            orderId = orderId,
            userId = userId,
            userCouponId = userCouponId,
        )
    }
}
