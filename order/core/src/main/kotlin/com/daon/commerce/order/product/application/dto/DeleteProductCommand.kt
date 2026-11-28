package com.daon.commerce.order.product.application.dto

data class DeleteProductCommand(val productId: Long, val expectedVersion: Long? = null)
