package com.commerce.order.checkout.application.dto

import com.commerce.order.payment.application.dto.PayResult

data class PlaceCheckoutOrderResult(val orderId: Long, val payResult: PayResult)
