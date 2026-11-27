package commerce.order.product.presentation.api.dto

import commerce.order.product.application.dto.CreateProductCommand

data class CreateProductRequest(
    val name: String,
    val price: Long,
    val stock: Int,
) {
    fun toCommand(): CreateProductCommand {
        return CreateProductCommand(
            name = name,
            price = price,
            stock = stock,
        )
    }
}
