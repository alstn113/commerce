package com.commerce.order.cart.application.dto

data class ChangeCartItemQuantityCommand(val userId: Long, val skuId: Long, val quantity: Int)
