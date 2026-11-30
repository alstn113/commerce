package com.commerce.order.checkout.application.dto

data class CreateCheckoutCommand(val userId: Long, val skuIds: Set<Long>)
