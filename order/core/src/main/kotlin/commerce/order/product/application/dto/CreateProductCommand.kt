package commerce.order.product.application.dto

data class CreateProductCommand(
    val name: String,
    val price: Long,
    val stock: Int,
)
