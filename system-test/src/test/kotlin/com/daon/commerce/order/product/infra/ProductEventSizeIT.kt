package com.daon.commerce.order.product.infra

import com.daon.commerce.order.product.application.dto.NewSku
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.system.support.AbstractIntegrationTest
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.longs.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ProductEventSizeIT : AbstractIntegrationTest() {
    private fun payloadBytes(productId: Long): Long {
        return orderDatabase
            .sql("SELECT LENGTH(payload) FROM product_events WHERE product_id = ?")
            .param(productId)
            .query(Long::class.java)
            .single()
    }

    @Test
    fun `옵션 값이 최대 길이인 SKU 100개를 가진 상품의 사건도 TEXT 컬럼에 들어간다`() {
        val created = productWithSkus(
            name = "가".repeat(Product.MAX_NAME_LENGTH),
            optionNames = listOf(
                "나".repeat(Product.MAX_OPTION_NAME_LENGTH),
                "다".repeat(Product.MAX_OPTION_NAME_LENGTH),
            ),
            skus = (1..Sku.MAX_ALIVE).map { index ->
                NewSku(
                    price = Product.MAX_PRICE,
                    stock = Sku.MAX_STOCK,
                    firstOptionValue = "라".repeat(Sku.MAX_OPTION_VALUE_LENGTH - 3) + index.toString().padStart(3, '0'),
                    secondOptionValue = "마".repeat(Sku.MAX_OPTION_VALUE_LENGTH - 3) + index.toString().padStart(3, '0'),
                )
            },
        )

        val bytes = payloadBytes(created.productId)

        bytes shouldBeGreaterThan 30_000
        bytes shouldBeLessThan TEXT_MAX_BYTES
        productEvents(created.productId).single()["data"]["skus"].size() shouldBe Sku.MAX_ALIVE
    }

    @Test
    fun `보충 문자로 채운 옵션 값도 UTF-16 길이 기준 한도 안에서 TEXT 컬럼에 들어간다`() {
        val supplementary = "𠀀".repeat(Sku.MAX_OPTION_VALUE_LENGTH / 2 - 2)
        val created = productWithSkus(
            optionNames = listOf("색상", "사이즈"),
            skus = (1..Sku.MAX_ALIVE).map { index ->
                NewSku(
                    price = 1_000,
                    stock = 1,
                    firstOptionValue = supplementary + index.toString().padStart(3, '0'),
                    secondOptionValue = supplementary + index.toString().padStart(3, '0'),
                )
            },
        )

        payloadBytes(created.productId) shouldBeLessThan TEXT_MAX_BYTES
    }

    companion object {
        private const val TEXT_MAX_BYTES = 65_535L
    }
}
