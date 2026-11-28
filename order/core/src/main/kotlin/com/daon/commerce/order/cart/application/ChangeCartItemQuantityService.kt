package com.daon.commerce.order.cart.application

import com.daon.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand
import com.daon.commerce.order.cart.application.exception.CartLimitExceededException
import com.daon.commerce.order.cart.application.port.CartRepository
import com.daon.commerce.order.cart.domain.CartLimits
import com.daon.commerce.order.product.application.exception.SkuNotFoundException
import com.daon.commerce.order.product.application.exception.SkuUnavailableException
import com.daon.commerce.order.product.application.port.SkuRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ChangeCartItemQuantityService(
    private val cartRepository: CartRepository,
    private val skuRepository: SkuRepository,
) {
    @Transactional
    operator fun invoke(command: ChangeCartItemQuantityCommand) {
        if (command.quantity <= 0) {
            cartRepository.remove(
                userId = command.userId,
                skuId = command.skuId,
            )
            return
        }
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
        if (command.skuId !in quantities) {
            return
        }
        quantities[command.skuId] = command.quantity
        if (!CartLimits.isWithin(quantities.values)) {
            throw CartLimitExceededException()
        }
        cartRepository.setQuantity(
            userId = command.userId,
            skuId = command.skuId,
            quantity = command.quantity,
        )
    }
}
