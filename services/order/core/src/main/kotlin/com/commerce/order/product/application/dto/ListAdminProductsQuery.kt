package com.commerce.order.product.application.dto

import com.commerce.order.product.domain.ProductStatus

data class ListAdminProductsQuery(val status: ProductStatus?, val before: Long?, val size: Int)
