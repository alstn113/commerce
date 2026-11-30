package com.commerce.order.checkout.application.dto

data class PlaceCheckoutOrderCommand(val userId: Long, val checkoutId: Long, val expectedAmount: Long)
