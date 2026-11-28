package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.event.ProductEvent
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class CreateProductService(
    private val productRepository: ProductRepository,
    private val productEventRepository: ProductEventRepository,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: CreateProductCommand): Long {
        require(command.price in 1..Product.MAX_PRICE && command.stock >= 0)
        val now = clock.instant()
        val product = productRepository.create(
            name = command.name,
            category = command.category,
            price = command.price,
            stock = command.stock,
            now = now,
        )
        productEventRepository.record(
            event = ProductEvent.Created(product),
            occurredAt = now,
        )
        return product.id
    }
}
