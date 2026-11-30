package com.commerce.order.cart.application.dto

data class AddCartItemCommand(val userId: Long, val skuId: Long, val quantity: Int)
