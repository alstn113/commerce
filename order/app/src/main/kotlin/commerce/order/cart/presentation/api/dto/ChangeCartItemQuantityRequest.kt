package commerce.order.cart.presentation.api.dto

import commerce.order.cart.application.dto.ChangeCartItemQuantityCommand

data class ChangeCartItemQuantityRequest(val quantity: Int) {
    fun toCommand(
        userId: Long,
        productId: Long,
    ): ChangeCartItemQuantityCommand {
        return ChangeCartItemQuantityCommand(
            userId = userId,
            productId = productId,
            quantity = quantity,
        )
    }
}
