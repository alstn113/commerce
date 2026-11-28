package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.dto.ChangeProductCommand
import com.daon.commerce.order.product.application.dto.ProductAdminResult
import com.daon.commerce.order.product.application.exception.InvalidSkuOptionsException
import com.daon.commerce.order.product.domain.ProductChange
import com.daon.commerce.order.product.domain.SkuOptionPolicy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ChangeProductService(private val productChangeHandler: ProductChangeHandler) {
    @Transactional
    operator fun invoke(command: ChangeProductCommand): ProductAdminResult {
        val before = productChangeHandler.lock(
            productId = command.productId,
            expectedVersion = command.expectedVersion,
        )
        val optionNames = command.optionNames?.map { optionName -> SkuOptionPolicy.normalize(optionName) }
        if (optionNames != null &&
            (optionNames.size != before.product.optionNames.size || !SkuOptionPolicy.isValidAxisNames(optionNames))
        ) {
            throw InvalidSkuOptionsException()
        }
        val after = before.withProductChange(
            ProductChange(
                name = command.name,
                category = command.category,
                optionNames = optionNames,
                status = command.status,
            ),
        )
        return ProductAdminResult.from(productChangeHandler.save(before, after))
    }
}
