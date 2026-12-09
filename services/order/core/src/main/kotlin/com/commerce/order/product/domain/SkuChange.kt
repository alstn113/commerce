package com.commerce.order.product.domain

data class SkuChange(val price: Long? = null, val status: SkuStatus? = null, val availableQuantity: Int? = null)
