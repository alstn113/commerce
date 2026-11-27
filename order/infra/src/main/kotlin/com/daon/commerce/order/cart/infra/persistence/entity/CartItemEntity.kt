package com.daon.commerce.order.cart.infra.persistence.entity

import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

@Entity
@Table(name = "cart_items")
@IdClass(CartItemId::class)
class CartItemEntity(
    @Id
    var userId: Long,
    @Id
    var productId: Long,
    var quantity: Int,
)
