package com.daon.commerce.order.cart.infra.persistence.repository

import com.daon.commerce.order.cart.application.dto.CartLine
import com.daon.commerce.order.cart.infra.persistence.entity.QCartItemEntity
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.infra.persistence.entity.QProductEntity
import com.daon.commerce.order.product.infra.persistence.entity.QSkuEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository

@Repository
class CartItemQueryRepository(private val queryFactory: JPAQueryFactory) {
    private val item = QCartItemEntity.cartItemEntity
    private val sku = QSkuEntity.skuEntity
    private val product = QProductEntity.productEntity

    fun lines(userId: Long): List<CartLine> {
        return queryFactory
            .select(
                sku.id,
                sku.productId,
                product.name,
                product.firstOptionName,
                product.secondOptionName,
                sku.firstOptionValue,
                sku.secondOptionValue,
                sku.priceAmount,
                item.quantity,
            ).from(item)
            .join(sku)
            .on(sku.id.eq(item.skuId))
            .join(product)
            .on(product.id.eq(sku.productId))
            .where(item.userId.eq(userId))
            .orderBy(sku.id.asc())
            .fetch()
            .map { tuple ->
                CartLine(
                    skuId = checkNotNull(tuple.get(sku.id)),
                    productId = checkNotNull(tuple.get(sku.productId)),
                    name = checkNotNull(tuple.get(product.name)),
                    optionSummary = Sku.optionSummaryOf(
                        optionNames = listOfNotNull(
                            tuple.get(product.firstOptionName),
                            tuple.get(product.secondOptionName),
                        ),
                        firstOptionValue = checkNotNull(tuple.get(sku.firstOptionValue)),
                        secondOptionValue = checkNotNull(tuple.get(sku.secondOptionValue)),
                    ),
                    price = checkNotNull(tuple.get(sku.priceAmount)),
                    quantity = checkNotNull(tuple.get(item.quantity)),
                )
            }
    }
}
