package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.CreateProductCommand
import com.daon.commerce.order.product.application.dto.CreatedProductResult
import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.application.exception.InvalidSkuOptionsException
import com.daon.commerce.order.product.application.exception.SkuOptionConflictException
import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.application.port.ProductRepository
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSnapshot
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuOptionPolicy
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.order.product.domain.event.ProductEvent
import com.daon.commerce.order.product.domain.service.RepresentativePricePolicy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant

@Service
class CreateProductService(
    private val productRepository: ProductRepository,
    private val skuRepository: SkuRepository,
    private val productEventRepository: ProductEventRepository,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: CreateProductCommand): CreatedProductResult {
        require(command.skus.size in 1..Sku.MAX_ALIVE)
        val optionNames = command.optionNames.map { optionName -> optionName.trim() }
        if (optionNames.size > Product.MAX_OPTION_AXES ||
            optionNames.any { optionName -> optionName.isEmpty() || optionName.length > Product.MAX_OPTION_NAME_LENGTH }
        ) {
            throw InvalidSkuOptionsException()
        }
        val drafts = command.skus.map { newSku -> draftOf(newSku, optionNames) }
        val now = clock.instant()
        val product = productRepository.create(
            name = command.name,
            category = command.category,
            optionNames = optionNames,
            price = RepresentativePricePolicy.of(drafts),
            now = now,
        )
        val skus = drafts.map { draft -> createSku(draft.copy(productId = product.id), now) }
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

    private fun draftOf(newSku: NewSku, optionNames: List<String>): Sku {
        require(newSku.price in 1..Product.MAX_PRICE && newSku.stock in 0..Sku.MAX_STOCK)
        val firstOptionValue = SkuOptionPolicy.normalize(newSku.firstOptionValue)
        val secondOptionValue = SkuOptionPolicy.normalize(newSku.secondOptionValue)
        if (!SkuOptionPolicy.isValid(optionNames, firstOptionValue, secondOptionValue)) {
            throw InvalidSkuOptionsException()
        }
        return Sku(
            id = Sku.NEW_ID,
            productId = Sku.NEW_ID,
            firstOptionValue = firstOptionValue,
            secondOptionValue = secondOptionValue,
            price = newSku.price,
            stock = newSku.stock,
            status = SkuStatus.ON_SALE,
            productStatus = ProductStatus.ON_SALE,
        )
    }

    private fun createSku(draft: Sku, now: Instant): Sku {
        val duplicated = skuRepository.hasOption(
            productId = draft.productId,
            firstOptionValue = draft.firstOptionValue,
            secondOptionValue = draft.secondOptionValue,
        )
        if (duplicated) {
            throw SkuOptionConflictException()
        }
        return skuRepository.create(
            sku = draft,
            now = now,
        )
    }
}
