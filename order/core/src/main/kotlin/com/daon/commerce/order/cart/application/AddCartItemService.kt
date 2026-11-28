package com.daon.commerce.order.cart.application

import com.daon.commerce.order.cart.application.dto.AddCartItemCommand
import com.daon.commerce.order.cart.application.exception.CartLimitExceededException
import com.daon.commerce.order.cart.application.port.CartRepository
import com.daon.commerce.order.cart.domain.CartLimits
import com.daon.commerce.order.product.application.exception.SkuNotFoundException
import com.daon.commerce.order.product.application.exception.SkuUnavailableException
import com.daon.commerce.order.product.application.port.SkuRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AddCartItemService(private val cartRepository: CartRepository, private val skuRepository: SkuRepository) {
    @Transactional
    operator fun invoke(command: AddCartItemCommand) {
        require(command.quantity > 0)
        if (command.quantity > CartLimits.MAX_QUANTITY_PER_LINE) {
            throw CartLimitExceededException()
        }
        val sku = skuRepository.findAll(listOf(command.skuId)).singleOrNull() ?: throw SkuNotFoundException()
        if (!sku.isPurchasable) {
            throw SkuUnavailableException()
        }
        cartRepository.lockOwner(command.userId)
        val quantities = cartRepository
            .entries(command.userId)
            .associate { entry -> entry.skuId to entry.quantity }
            .toMutableMap()
        quantities.merge(command.skuId, command.quantity, Int::plus)
        if (!CartLimits.isWithin(quantities.values)) {
            throw CartLimitExceededException()
        }
        cartRepository.add(
            userId = command.userId,
            skuId = command.skuId,
            quantity = command.quantity,
        )
    }
}
