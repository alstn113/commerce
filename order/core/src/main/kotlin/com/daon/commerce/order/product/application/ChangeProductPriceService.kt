package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeProductPriceCommand
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class ChangeProductPriceService(private val productRepository: ProductRepository) {
    operator fun invoke(command: ChangeProductPriceCommand) {
        productRepository.changePrice(
            productId = command.productId,
            price = command.price,
        )
    }
}
