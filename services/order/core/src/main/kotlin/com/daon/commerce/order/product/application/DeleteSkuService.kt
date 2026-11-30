package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.DeleteSkuCommand
import com.daon.commerce.order.product.application.exception.LastSkuRequiredException
import com.daon.commerce.order.product.application.exception.SkuNotFoundException
import com.daon.commerce.order.product.domain.SkuChange
import com.daon.commerce.order.product.domain.SkuStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class DeleteSkuService(private val productChangeHandler: ProductChangeHandler) {
    @Transactional
    operator fun invoke(command: DeleteSkuCommand) {
        val before = productChangeHandler.lock(
            productId = command.productId,
            expectedVersion = command.expectedVersion,
        )
        val sku = before.sku(command.skuId) ?: throw SkuNotFoundException()
        if (!sku.isAlive) {
            return
        }
        if (before.aliveSkus.size <= 1) {
            throw LastSkuRequiredException()
        }
        productChangeHandler.save(
            before = before,
            after = before.withSkuChange(
                skuId = command.skuId,
                change = SkuChange(status = SkuStatus.DELETED),
            ),
        )
    }
}
