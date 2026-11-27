package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CreateProductService(private val productRepository: ProductRepository) {
    @Transactional
    operator fun invoke(command: CreateProductCommand): Long {
        require(command.price > 0 && command.stock >= 0)
        return productRepository.create(
            name = command.name,
            price = command.price,
            stock = command.stock,
        )
    }
}
