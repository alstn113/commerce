package com.daon.commerce.order.cart.application

import com.daon.commerce.order.cart.application.dto.ChangeCartItemQuantityCommand
import com.daon.commerce.order.cart.application.port.CartRepository
import org.springframework.stereotype.Service

@Service
class ChangeCartItemQuantityService(private val cartRepository: CartRepository) {
    operator fun invoke(command: ChangeCartItemQuantityCommand) {
        if (command.quantity <= 0) {
            cartRepository.remove(
                userId = command.userId,
                productId = command.productId,
            )
            return
        }
        cartRepository.setQuantity(
            userId = command.userId,
            productId = command.productId,
            quantity = command.quantity,
        )
    }
}
