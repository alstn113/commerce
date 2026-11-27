package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.application.dto.ProductResult
import com.daon.commerce.order.product.domain.ProductChange
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ChangeProductService(private val productChangeHandler: ProductChangeHandler) {
    @Transactional
    operator fun invoke(command: ChangeProductCommand): ProductResult {
        val changed = productChangeHandler.change(
            productId = command.productId,
            expectedVersion = command.expectedVersion,
            change = ProductChange(
                name = command.name,
                category = command.category,
                price = command.price,
                status = command.status,
            ),
        )
        return ProductResult.from(changed)
    }
}
