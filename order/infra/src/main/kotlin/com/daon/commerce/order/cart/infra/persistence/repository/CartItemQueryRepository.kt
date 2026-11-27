package com.daon.commerce.order.cart.infra.persistence.repository

import com.daon.commerce.order.cart.application.dto.CartLine
import com.daon.commerce.order.cart.infra.persistence.entity.QCartItemEntity
import com.daon.commerce.order.product.infra.persistence.entity.QProductEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository

@Repository
class CartItemQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val item = QCartItemEntity.cartItemEntity
    private val product = QProductEntity.productEntity

    fun lines(userId: Long): List<CartLine> {
        return queryFactory
            .select(product.id, product.name, product.price, item.quantity)
            .from(item)
            .join(product)
            .on(product.id.eq(item.productId))
            .where(item.userId.eq(userId))
            .orderBy(product.id.asc())
            .fetch()
            .map { tuple ->
                CartLine(
                    productId = checkNotNull(tuple.get(product.id)),
                    name = checkNotNull(tuple.get(product.name)),
                    price = checkNotNull(tuple.get(product.price)),
                    quantity = checkNotNull(tuple.get(item.quantity)),
                )
            }
    }
}
