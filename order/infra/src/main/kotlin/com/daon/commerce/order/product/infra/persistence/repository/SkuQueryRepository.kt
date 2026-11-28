package com.daon.commerce.order.product.infra.persistence.repository

import com.daon.commerce.order.product.application.ProductReadPolicy
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.order.product.infra.persistence.entity.QSkuEntity
import com.querydsl.core.Tuple
import com.querydsl.jpa.impl.JPAQuery
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class SkuQueryRepository(private val queryFactory: JPAQueryFactory, private val productReadPolicy: ProductReadPolicy) {
    private val sku = QSkuEntity.skuEntity

    fun findAll(skuIds: Collection<Long>): List<Sku> {
        return selectSkus()
            .where(sku.id.`in`(skuIds))
            .orderBy(sku.id.asc())
            .fetch()
            .map { tuple -> tuple.toSku() }
    }

    fun findByProduct(productId: Long): List<Sku> {
        return selectSkus()
            .where(sku.productId.eq(productId))
            .orderBy(sku.id.asc())
            .fetch()
            .map { tuple -> tuple.toSku() }
    }

    fun decreaseStock(skuId: Long, quantity: Int): Boolean {
        val updated = queryFactory
            .update(sku)
            .set(sku.stock, sku.stock.subtract(quantity))
            .where(
                sku.id.eq(skuId),
                sku.status.eq(SkuStatus.ON_SALE),
                sku.productStatus.eq(ProductStatus.ON_SALE),
                sku.stock.goe(quantity),
            ).execute()
        return updated == 1L
    }

    fun update(changed: Sku, now: Instant) {
        queryFactory
            .update(sku)
            .set(sku.priceAmount, changed.price)
            .set(sku.status, changed.status)
            .set(sku.productStatus, changed.productStatus)
            .set(sku.updatedAt, now)
            .where(sku.id.eq(changed.id))
            .execute()
    }

    fun availableStockOf(productIds: Collection<Long>): Map<Long, Int> {
        val total = sku.stock.sumLong()
        return queryFactory
            .select(sku.productId, total)
            .from(sku)
            .where(sku.productId.`in`(productIds), sku.status.eq(SkuStatus.ON_SALE))
            .groupBy(sku.productId)
            .setHint(QUERY_TIMEOUT_HINT, productReadPolicy.lookupQueryTimeout.toMillis().toInt())
            .fetch()
            .associate { tuple -> checkNotNull(tuple.get(sku.productId)) to checkNotNull(tuple.get(total)).toInt() }
    }

    private fun selectSkus(): JPAQuery<Tuple> {
        return queryFactory
            .select(
                sku.id,
                sku.productId,
                sku.firstOptionValue,
                sku.secondOptionValue,
                sku.priceAmount,
                sku.stock,
                sku.status,
                sku.productStatus,
            ).from(sku)
    }

    private fun Tuple.toSku(): Sku {
        return Sku(
            id = checkNotNull(get(sku.id)),
            productId = checkNotNull(get(sku.productId)),
            firstOptionValue = checkNotNull(get(sku.firstOptionValue)),
            secondOptionValue = checkNotNull(get(sku.secondOptionValue)),
            price = checkNotNull(get(sku.priceAmount)),
            stock = checkNotNull(get(sku.stock)),
            status = checkNotNull(get(sku.status)),
            productStatus = checkNotNull(get(sku.productStatus)),
        )
    }

    companion object {
        private const val QUERY_TIMEOUT_HINT = "jakarta.persistence.query.timeout"
    }
}
