package com.daon.commerce.order.product.domain.service

import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus

object RepresentativePricePolicy {
    fun of(skus: List<Sku>): Long {
        val alive = skus.filter { sku -> sku.isAlive }
        check(alive.isNotEmpty()) { "상품에는 삭제되지 않은 SKU가 하나 이상 있어야 합니다" }
        val onSale = alive.filter { sku -> sku.status == SkuStatus.ON_SALE }
        return onSale.ifEmpty { alive }.minOf { sku -> sku.price }
    }
}
