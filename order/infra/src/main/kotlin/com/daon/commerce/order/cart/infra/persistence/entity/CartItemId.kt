package com.daon.commerce.order.cart.infra.persistence.entity

import java.io.Serializable

data class CartItemId(
    val userId: Long = 0,
    val productId: Long = 0,
) : Serializable
