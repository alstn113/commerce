package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.DeleteProductCommand
import com.daon.commerce.order.product.domain.ProductChange
import com.daon.commerce.order.product.domain.ProductStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class DeleteProductService(private val productChangeHandler: ProductChangeHandler) {
    @Transactional
    operator fun invoke(command: DeleteProductCommand) {
        productChangeHandler.change(
            productId = command.productId,
            expectedVersion = null,
            change = ProductChange(status = ProductStatus.DELETED),
        )
    }
}
