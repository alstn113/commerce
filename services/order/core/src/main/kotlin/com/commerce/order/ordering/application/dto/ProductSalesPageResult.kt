package com.commerce.order.ordering.application.dto

data class ProductSalesPageResult(val items: List<ProductSaleResult>, val nextCursor: String?)
