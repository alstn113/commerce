package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.Sku

data class NewSku(
    val price: Long,
    val availableQuantity: Int,
    val firstOptionValue: String = Sku.NO_OPTION,
    val secondOptionValue: String = Sku.NO_OPTION,
)
