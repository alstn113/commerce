package com.commerce.order.product.application

import com.commerce.order.product.application.dto.ProductAdminResult
import com.commerce.order.product.application.dto.ProductQuery
import com.commerce.order.product.application.exception.ProductNotFoundException
import com.commerce.order.product.domain.ProductSnapshot
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

// 왜: 관리자는 판매 중지·삭제된 SKU와 남은 재고까지 봐야 해서 손님용 상세와 따로 읽는다(잠그지 않음)
@Service
class GetProductAdminService(
    private val productRepository: ProductRepository,
    private val skuRepository: SkuRepository,
) {
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    operator fun invoke(query: ProductQuery): ProductAdminResult {
        val product = productRepository.find(query.productId)
        if (product == null || product.isDeleted) {
            throw ProductNotFoundException()
        }
        return ProductAdminResult.from(
            ProductSnapshot(product = product, skus = skuRepository.findByProduct(product.id)),
        )
    }
}
