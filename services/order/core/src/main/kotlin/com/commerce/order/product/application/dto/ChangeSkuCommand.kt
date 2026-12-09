package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.SkuStatus

data class ChangeSkuCommand(
    val productId: Long,
    val skuId: Long,
    val expectedVersion: Long? = null,
    val price: Long? = null,
    val status: SkuStatus? = null,
    val availableQuantity: Int? = null,
)
