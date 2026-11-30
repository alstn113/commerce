package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeSkuCommand
import com.daon.commerce.order.product.application.dto.ProductAdminResult
import com.daon.commerce.order.product.application.exception.InvalidSkuStatusException
import com.daon.commerce.order.product.application.exception.SkuLimitExceededException
import com.daon.commerce.order.product.application.exception.SkuNotFoundException
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuChange
import com.daon.commerce.order.product.domain.SkuStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ChangeSkuService(private val productChangeHandler: ProductChangeHandler) {
    @Transactional
    operator fun invoke(command: ChangeSkuCommand): ProductAdminResult {
        val before = productChangeHandler.lock(
            productId = command.productId,
            expectedVersion = command.expectedVersion,
        )
        val sku = before.sku(command.skuId) ?: throw SkuNotFoundException()
        val restoring = sku.status == SkuStatus.DELETED
        if (command.status == SkuStatus.DELETED || (restoring && command.status != SkuStatus.SUSPENDED)) {
            throw InvalidSkuStatusException()
        }
        if (restoring && before.aliveSkus.size >= Sku.MAX_ALIVE) {
            throw SkuLimitExceededException()
        }
        val after = before.withSkuChange(
            skuId = command.skuId,
            change = SkuChange(
                price = command.price,
                status = command.status,
            ),
        )
        return ProductAdminResult.from(productChangeHandler.save(before, after))
    }
}
