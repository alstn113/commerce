package com.daon.commerce.order.product.infra.persistence.repository

import com.daon.commerce.order.product.application.ProductReadPolicy
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSearchCondition
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.order.product.infra.persistence.entity.QProductEntity
import com.daon.commerce.order.product.infra.persistence.entity.QSkuEntity
import com.querydsl.core.Tuple
import com.querydsl.core.types.dsl.BooleanExpression
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQuery
import com.querydsl.jpa.impl.JPAQueryFactory
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Duration
import java.time.Instant

@Repository
class ProductQueryRepository(
    private val queryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
    private val productReadPolicy: ProductReadPolicy,
) {
    private val product = QProductEntity.productEntity
    private val sku = QSkuEntity.skuEntity

    fun update(changed: Product, now: Instant) {
        queryFactory
            .update(product)
            .set(product.name, changed.name)
            .set(product.category, changed.category)
            .set(product.representativeAmount, changed.price)
            .set(product.firstOptionName, changed.optionNames.getOrNull(0))
            .set(product.secondOptionName, changed.optionNames.getOrNull(1))
            .set(product.status, changed.status)
            .set(product.version, product.version.add(1))
            .set(product.updatedAt, now)
            .where(product.id.eq(changed.id))
            .execute()
    }

    fun find(productId: Long): Product? {
        return selectProducts()
            .where(product.id.eq(productId))
            .fetchOne()
            ?.toProduct()
    }

    fun findAll(productIds: Collection<Long>): List<Product> {
        return selectProducts()
            .where(product.id.`in`(productIds))
            .orderBy(product.id.asc())
            .withTimeout(productReadPolicy.lookupQueryTimeout)
            .fetch()
            .map { tuple -> tuple.toProduct() }
    }

    fun findOnSale(category: String?, before: Long?, limit: Int): List<Product> {
        return selectProducts()
            .where(
                product.status.eq(ProductStatus.ON_SALE),
                category?.let { value -> product.category.eq(value) },
                before?.let { value -> product.id.lt(value) },
            ).orderBy(product.id.desc())
            .limit(limit.toLong())
            .withTimeout(productReadPolicy.lookupQueryTimeout)
            .fetch()
            .map { tuple -> tuple.toProduct() }
    }

    fun scan(afterId: Long, limit: Int): List<Product> {
        return selectProducts()
            .where(product.id.gt(afterId))
            .orderBy(product.id.asc())
            .limit(limit.toLong())
            .withTimeout(productReadPolicy.queryTimeout)
            .fetch()
            .map { tuple -> tuple.toProduct() }
    }

    fun searchByLike(condition: ProductSearchCondition): List<Product> {
        return selectProducts()
            .where(
                product.status.eq(ProductStatus.ON_SALE),
                hasSellableStock(),
                product.name.contains(condition.keyword),
                condition.category?.let { value -> product.category.eq(value) },
                condition.minPrice?.let { value -> product.representativeAmount.goe(value) },
                condition.maxPrice?.let { value -> product.representativeAmount.loe(value) },
                condition.before?.let { value -> product.id.lt(value) },
            ).orderBy(product.id.desc())
            .limit(condition.limit.toLong())
            .withTimeout(productReadPolicy.queryTimeout)
            .fetch()
            .map { tuple -> tuple.toProduct() }
    }

    fun searchByFulltext(condition: ProductSearchCondition): List<Product> {
        val phrase = condition.keyword.replace(BOOLEAN_OPERATORS, " ").trim()
        if (phrase.length < MIN_PHRASE_LENGTH) {
            return emptyList()
        }
        val clauses = mutableListOf(
            "MATCH(name) AGAINST (:phrase IN BOOLEAN MODE)",
            "status = 'ON_SALE'",
            SELLABLE_STOCK,
        )
        val parameters = mutableListOf<Pair<String, Any>>("phrase" to "\"$phrase\"", "limit" to condition.limit)
        condition.category?.let { value ->
            clauses += "category = :category"
            parameters += "category" to value
        }
        condition.minPrice?.let { value ->
            clauses += "representative_amount >= :minPrice"
            parameters += "minPrice" to value
        }
        condition.maxPrice?.let { value ->
            clauses += "representative_amount <= :maxPrice"
            parameters += "maxPrice" to value
        }
        condition.before?.let { value ->
            clauses += "id < :before"
            parameters += "before" to value
        }
        val query = entityManager.createNativeQuery(
            """
            SELECT id FROM products
            WHERE ${clauses.joinToString(" AND ")}
            ORDER BY id DESC
            LIMIT :limit
            """.trimIndent(),
        )
        parameters.forEach { (name, value) -> query.setParameter(name, value) }
        query.setHint(QUERY_TIMEOUT_HINT, productReadPolicy.queryTimeout.toMillis().toInt())
        val ids = query.resultList.map { row -> (row as Number).toLong() }
        if (ids.isEmpty()) {
            return emptyList()
        }
        return findAll(ids).sortedByDescending { found -> found.id }
    }

    private fun selectProducts(): JPAQuery<Tuple> {
        return queryFactory
            .select(
                product.id,
                product.name,
                product.category,
                product.representativeAmount,
                product.firstOptionName,
                product.secondOptionName,
                product.status,
                product.version,
            ).from(product)
    }

    private fun hasSellableStock(): BooleanExpression {
        // 왜: EXISTS는 SKU를 바깥으로 돌리는 세미조인으로 풀려 상품 id 역순 조기 종료를 잃으므로 집계 스칼라 비교로 상품마다 UK 앞 컬럼을 찾습니다
        return JPAExpressions
            .select(sku.stock.max())
            .from(sku)
            .where(sku.productId.eq(product.id), sku.status.eq(SkuStatus.ON_SALE))
            .gt(0)
    }

    private fun <T> JPAQuery<T>.withTimeout(timeout: Duration): JPAQuery<T> {
        return setHint(QUERY_TIMEOUT_HINT, timeout.toMillis().toInt())
    }

    private fun Tuple.toProduct(): Product {
        return Product(
            id = checkNotNull(get(product.id)),
            name = checkNotNull(get(product.name)),
            category = checkNotNull(get(product.category)),
            price = checkNotNull(get(product.representativeAmount)),
            optionNames = listOfNotNull(get(product.firstOptionName), get(product.secondOptionName)),
            status = checkNotNull(get(product.status)),
            version = checkNotNull(get(product.version)),
        )
    }

    companion object {
        private const val QUERY_TIMEOUT_HINT = "jakarta.persistence.query.timeout"
        private const val MIN_PHRASE_LENGTH = 2
        private const val SELLABLE_STOCK =
            "(SELECT MAX(skus.stock) FROM skus WHERE skus.product_id = products.id AND skus.status = 'ON_SALE') > 0"
        private val BOOLEAN_OPERATORS = Regex("[\"+\\-<>()~*@]")
    }
}
