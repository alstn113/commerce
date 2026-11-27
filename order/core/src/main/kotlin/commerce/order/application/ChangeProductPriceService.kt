package commerce.order.application

import commerce.order.application.port.ProductRepository
import org.springframework.stereotype.Service

@Service
class ChangeProductPriceService(private val products: ProductRepository) {
    operator fun invoke(productId: Long, price: Long) = products.changePrice(productId, price)
}
