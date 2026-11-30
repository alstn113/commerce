package com.commerce.order.cart.application.dto

data class RemoveCartItemCommand(val userId: Long, val skuId: Long)
