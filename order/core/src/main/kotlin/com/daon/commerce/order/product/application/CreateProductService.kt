package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.dto.CreatedProductResult
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSnapshot
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.order.product.domain.event.ProductEvent
import com.daon.commerce.order.product.domain.service.RepresentativePricePolicy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class CreateProductService(
    private val productRepository: ProductRepository,
    private val skuRepository: SkuRepository,
    private val productEventRepository: ProductEventRepository,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: CreateProductCommand): CreatedProductResult {
        require(command.skus.isNotEmpty())
        val now = clock.instant()
        val drafts = command.skus.map { newSku ->
            require(newSku.price in 1..Product.MAX_PRICE && newSku.stock in 0..Sku.MAX_STOCK)
            Sku(
                id = Sku.NEW_ID,
                productId = Sku.NEW_ID,
                firstOptionValue = newSku.firstOptionValue,
                secondOptionValue = newSku.secondOptionValue,
                price = newSku.price,
                stock = newSku.stock,
                status = SkuStatus.ON_SALE,
                productStatus = ProductStatus.ON_SALE,
            )
        }
        val product = productRepository.create(
            name = command.name,
            category = command.category,
            optionNames = command.optionNames,
            price = RepresentativePricePolicy.of(drafts),
            now = now,
        )
        val skus = drafts.map { draft ->
            skuRepository.create(
                sku = draft.copy(productId = product.id),
                now = now,
            )
        }
        productEventRepository.record(
            event = ProductEvent.Created(
                ProductSnapshot(
                    product = product,
                    skus = skus,
                ),
            ),
            occurredAt = now,
        )
        return CreatedProductResult(
            productId = product.id,
            skuIds = skus.map { sku -> sku.id },
        )
    }
}
