package commerce.order.product.application

import commerce.order.product.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class ChangeProductPriceService(private val products: ProductRepository) {
    operator fun invoke(productId: Long, price: Long) = products.changePrice(productId, price)
}
