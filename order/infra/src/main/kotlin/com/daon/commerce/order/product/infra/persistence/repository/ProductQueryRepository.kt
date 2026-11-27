package com.daon.commerce.order.product.infra.persistence.repository

import com.daon.commerce.order.product.infra.persistence.entity.QProductEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository

@Repository
class ProductQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val product = QProductEntity.productEntity

    fun decreaseStock(
        productId: Long,
        quantity: Int,
    ): Boolean {
        val update =
            queryFactory
                .update(product)
                .set(product.stock, product.stock.subtract(quantity))
                .where(product.id.eq(productId), product.stock.goe(quantity))
        return update.execute() == 1L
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
