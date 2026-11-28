package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.application.dto.ProductResult
import com.daon.commerce.order.product.domain.ProductChange
import com.daon.commerce.order.product.domain.SkuChange
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ChangeProductService(private val productChangeHandler: ProductChangeHandler) {
    @Transactional
    operator fun invoke(command: ChangeProductCommand): ProductResult {
        val before = productChangeHandler.lock(
            productId = command.productId,
            expectedVersion = command.expectedVersion,
        )
        val productChanged = before.withProductChange(
            ProductChange(
                name = command.name,
                category = command.category,
                status = command.status,
            ),
        )
        val after = if (command.price == null) {
            productChanged
        } else {
            productChanged.withSkuChange(
                skuId = before.aliveSkus.single().id,
                change = SkuChange(price = command.price),
            )
        }
        return ProductResult.from(productChangeHandler.save(before, after))
    }
}
