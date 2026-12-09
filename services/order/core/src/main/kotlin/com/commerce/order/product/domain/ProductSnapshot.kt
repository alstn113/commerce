package com.commerce.order.product.domain

import com.commerce.order.product.domain.service.RepresentativePricePolicy

data class ProductSnapshot(val product: Product, val skus: List<Sku>) {
    val aliveSkus: List<Sku>
        get() {
            return skus.filter { sku -> sku.isAlive }
        }

    val availableQuantity: Long
        get() {
            return skus.filter { sku -> sku.status == SkuStatus.ON_SALE }.sumOf { sku -> sku.availableQuantity }
        }

    fun sku(skuId: Long): Sku? {
        return skus.firstOrNull { sku -> sku.id == skuId }
    }

    fun withProductChange(change: ProductChange): ProductSnapshot {
        val changed = product.change(change)
        return copy(
            product = changed,
            skus = skus.map { sku -> sku.withProductStatus(changed.status) },
        )
    }

    fun withSkuChange(skuId: Long, change: SkuChange): ProductSnapshot {
        val changed = checkNotNull(sku(skuId)) { "SKU $skuId 는 상품 ${product.id} 의 것이 아닙니다" }.change(change)
        return copy(skus = skus.map { sku -> if (sku.id == skuId) changed else sku }).withRepresentativePrice()
    }

    fun withAddedSku(sku: Sku): ProductSnapshot {
        return copy(skus = skus + sku).withRepresentativePrice()
    }

    fun withRepresentativePrice(): ProductSnapshot {
        return copy(product = product.copy(price = RepresentativePricePolicy.of(skus)))
    }
}
