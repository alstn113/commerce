package com.daon.commerce.order.cart.infra.persistence.repository

import com.daon.commerce.order.cart.application.dto.CartEntry
import com.daon.commerce.order.cart.application.dto.CartLine
import com.daon.commerce.order.cart.domain.CartUnavailableReason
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

    fun entries(userId: Long): List<CartEntry> {
        return queryFactory
            .select(item.skuId, item.quantity)
            .from(item)
            .where(item.userId.eq(userId))
            .orderBy(item.skuId.asc())
            .fetch()
            .map { tuple ->
                CartEntry(
                    skuId = checkNotNull(tuple.get(item.skuId)),
                    quantity = checkNotNull(tuple.get(item.quantity)),
                )
            }
    }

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
                sku.stock,
                sku.status,
                sku.productStatus,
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
                val quantity = checkNotNull(tuple.get(item.quantity))
                val optionNames = listOfNotNull(tuple.get(product.firstOptionName), tuple.get(product.secondOptionName))
                val lineSku = Sku(
                    id = checkNotNull(tuple.get(sku.id)),
                    productId = checkNotNull(tuple.get(sku.productId)),
                    firstOptionValue = checkNotNull(tuple.get(sku.firstOptionValue)),
                    secondOptionValue = checkNotNull(tuple.get(sku.secondOptionValue)),
                    price = checkNotNull(tuple.get(sku.priceAmount)),
                    stock = checkNotNull(tuple.get(sku.stock)),
                    status = checkNotNull(tuple.get(sku.status)),
                    productStatus = checkNotNull(tuple.get(sku.productStatus)),
                )
                CartLine(
                    skuId = lineSku.id,
                    productId = lineSku.productId,
                    name = checkNotNull(tuple.get(product.name)),
                    optionSummary = lineSku.optionSummary(optionNames),
                    price = lineSku.price,
                    quantity = quantity,
                    unavailableReason = CartUnavailableReason.of(
                        sku = lineSku,
                        quantity = quantity,
                    ),
                )
            }
    }
}
