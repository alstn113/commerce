package com.commerce.order.checkout.presentation.api.dto

import com.commerce.order.checkout.application.dto.PlaceCheckoutOrderResult
import com.commerce.order.payment.presentation.api.dto.PaymentResponse

data class PlaceCheckoutOrderResponse(
    val orderId: Long,
    val status: Int,
    val code: String,
    val attemptId: String?,
    val amount: Long?,
) {
    companion object {
        fun from(result: PlaceCheckoutOrderResult): PlaceCheckoutOrderResponse {
            val payment = PaymentResponse.from(result.payResult)
            return PlaceCheckoutOrderResponse(
                orderId = result.orderId,
                status = payment.status,
                code = payment.code,
                attemptId = payment.attemptId,
                amount = payment.amount,
            )
        }
    }
}
