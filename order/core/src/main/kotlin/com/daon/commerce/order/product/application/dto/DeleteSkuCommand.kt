package com.daon.commerce.order.product.application.dto

data class DeleteSkuCommand(val productId: Long, val skuId: Long, val expectedVersion: Long? = null)
