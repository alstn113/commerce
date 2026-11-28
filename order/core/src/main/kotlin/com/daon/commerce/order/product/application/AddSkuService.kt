package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.AddSkuCommand
import com.daon.commerce.order.product.application.dto.AddedSkuResult
import com.daon.commerce.order.product.application.exception.InvalidSkuOptionsException
import com.daon.commerce.order.product.application.exception.SkuLimitExceededException
import com.daon.commerce.order.product.application.exception.SkuOptionConflictException
import com.daon.commerce.order.product.application.port.SkuRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuOptionPolicy
import com.daon.commerce.order.product.domain.SkuStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AddSkuService(private val productChangeHandler: ProductChangeHandler, private val skuRepository: SkuRepository) {
    @Transactional
    operator fun invoke(command: AddSkuCommand): AddedSkuResult {
        require(command.price in 1..Product.MAX_PRICE && command.stock in 0..Sku.MAX_STOCK)
        val before = productChangeHandler.lock(
            productId = command.productId,
            expectedVersion = command.expectedVersion,
        )
        val firstOptionValue = SkuOptionPolicy.normalize(command.firstOptionValue)
        val secondOptionValue = SkuOptionPolicy.normalize(command.secondOptionValue)
        if (!SkuOptionPolicy.isValid(before.product.optionNames, firstOptionValue, secondOptionValue)) {
            throw InvalidSkuOptionsException()
        }
        if (before.skus.size >= Sku.MAX_TOTAL || before.aliveSkus.size >= Sku.MAX_ALIVE) {
            throw SkuLimitExceededException()
        }
        val duplicated = skuRepository.hasOption(
            productId = command.productId,
            firstOptionValue = firstOptionValue,
            secondOptionValue = secondOptionValue,
        )
        if (duplicated) {
            throw SkuOptionConflictException()
        }
        val saved = productChangeHandler.save(
            before = before,
            after = before.withAddedSku(
                Sku(
                    id = Sku.NEW_ID,
                    productId = command.productId,
                    firstOptionValue = firstOptionValue,
                    secondOptionValue = secondOptionValue,
                    price = command.price,
                    stock = command.stock,
                    status = SkuStatus.ON_SALE,
                    productStatus = before.product.status,
                ),
            ),
        )
        return AddedSkuResult(
            skuId = saved.skus.last().id,
            version = saved.product.version,
        )
    }
}
