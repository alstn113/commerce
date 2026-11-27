package commerce.order.product.application

import commerce.order.product.application.dto.ChangeProductPriceCommand
import commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class ChangeProductPriceService(private val productRepository: ProductRepository) {
    operator fun invoke(command: ChangeProductPriceCommand) {
        productRepository.changePrice(
            productId = command.productId,
            price = command.price,
        )
    }
}
