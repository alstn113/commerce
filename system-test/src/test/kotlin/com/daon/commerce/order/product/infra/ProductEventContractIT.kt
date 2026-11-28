package com.daon.commerce.order.product.infra

import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductSnapshot
import com.daon.commerce.order.product.domain.ProductStatus
import com.daon.commerce.order.product.domain.Sku
import com.daon.commerce.order.product.domain.SkuStatus
import com.daon.commerce.order.product.domain.event.ProductEvent
import com.daon.commerce.system.support.AbstractIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class ProductEventContractIT : AbstractIntegrationTest() {
    @Autowired lateinit var productEventRepository: ProductEventRepository

    @ParameterizedTest(name = "{0}")
    @MethodSource("events")
    fun `상품 사건 JSON은 v1 fixture와 같다`(fixture: String, event: ProductEvent) {
        productEventRepository.record(
            event = event,
            occurredAt = Instant.parse("2026-11-27T01:02:03.456Z"),
        )
        val payload = orderDatabase
            .sql("SELECT payload FROM product_events")
            .query(String::class.java)
            .single()
        val objectMapper = jacksonObjectMapper()
        val written = objectMapper.readTree(payload) as ObjectNode
        val fixtureJson = checkNotNull(javaClass.getResource("/contracts/product-events/v1/$fixture.json")).readText()
        val expected = objectMapper.readTree(fixtureJson) as ObjectNode
        written.remove("eventId").asString().length shouldBe EVENT_ID_LENGTH
        expected.remove("eventId")
        written shouldBe expected
    }

    companion object {
        const val EVENT_ID_LENGTH = 36

        private fun product(version: Long, status: ProductStatus, optionNames: List<String>): Product {
            return Product(
                id = 42,
                name = "애플워치 SE 44mm",
                category = "cat-017",
                price = 299_000,
                optionNames = optionNames,
                status = status,
                version = version,
            )
        }

        private fun sku(
            id: Long,
            optionValues: Pair<String, String>,
            price: Long,
            status: SkuStatus,
            productStatus: ProductStatus,
        ): Sku {
            return Sku(
                id = id,
                productId = 42,
                firstOptionValue = optionValues.first,
                secondOptionValue = optionValues.second,
                price = price,
                stock = 12,
                status = status,
                productStatus = productStatus,
            )
        }

        private fun optionSkus(productStatus: ProductStatus): List<Sku> {
            return listOf(
                sku(9001, "빨강" to "M", 299_000, SkuStatus.ON_SALE, productStatus),
                sku(9002, "파랑" to "L", 309_000, SkuStatus.SUSPENDED, productStatus),
                sku(9003, "초록" to "S", 289_000, SkuStatus.DELETED, productStatus),
            )
        }

        @JvmStatic
        fun events(): List<Arguments> {
            val optionNames = listOf("색상", "사이즈")
            val defaultSku = sku(9001, "" to "", 299_000, SkuStatus.ON_SALE, ProductStatus.ON_SALE)
            return listOf(
                Arguments.of(
                    "PRODUCT_CREATED",
                    ProductEvent.Created(
                        ProductSnapshot(
                            product = product(1, ProductStatus.ON_SALE, emptyList()),
                            skus = listOf(defaultSku),
                        ),
                    ),
                ),
                Arguments.of(
                    "PRODUCT_UPDATED",
                    ProductEvent.Updated(
                        ProductSnapshot(
                            product = product(7, ProductStatus.ON_SALE, optionNames),
                            skus = optionSkus(ProductStatus.ON_SALE),
                        ),
                    ),
                ),
                Arguments.of(
                    "PRODUCT_DELETED",
                    ProductEvent.Deleted(
                        ProductSnapshot(
                            product = product(8, ProductStatus.DELETED, optionNames),
                            skus = optionSkus(ProductStatus.DELETED),
                        ),
                    ),
                ),
            )
        }
    }
}
