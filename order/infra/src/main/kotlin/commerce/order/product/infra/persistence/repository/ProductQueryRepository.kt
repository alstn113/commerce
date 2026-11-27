package commerce.order.product.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.order.common.infra.persistence.executeFresh
import commerce.order.product.infra.persistence.entity.QProductEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository

@Repository
class ProductQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
    private val product = QProductEntity.productEntity

    fun decreaseStockIfEnough(
        productId: Long,
        quantity: Int,
    ): Boolean {
        val update =
            queryFactory
                .update(product)
                .set(product.stock, product.stock.subtract(quantity))
                .where(product.id.eq(productId), product.stock.goe(quantity))
        return entityManager.executeFresh(update) == 1L
    }

    fun stockOf(productIds: Collection<Long>): Map<Long, Int> {
        return queryFactory
            .select(product.id, product.stock)
            .from(product)
            .where(product.id.`in`(productIds))
            .fetch()
            .associate { tuple -> checkNotNull(tuple.get(product.id)) to checkNotNull(tuple.get(product.stock)) }
    }
}
