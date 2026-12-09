package com.commerce.order.product.infra

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.product.application.ProductEventRepository
import com.commerce.order.product.domain.ProductSnapshot
import com.commerce.order.product.domain.ProductStatus
import com.commerce.order.product.domain.Sku
import com.commerce.order.product.domain.SkuStatus
import com.commerce.order.product.domain.event.ProductEvent
import com.commerce.order.product.domain.product
import com.commerce.order.product.domain.sku
import com.commerce.support.Contracts
import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class ProductEventContractIT : OrderIntegrationTest() {
    @Autowired lateinit var productEventRepository: ProductEventRepository

    @ParameterizedTest(name = "{0}")
    @MethodSource("events")
    fun `상품 사건 JSON은 v1 fixture와 같다`(fixture: String, event: ProductEvent) {
        productEventRepository.record(
            event = event,
            occurredAt = Instant.parse("2026-11-27T01:02:03.456Z"),
        )
        val payload = orderDatabase
            .sql("SELECT payload FROM product_outbox_events")
            .query(String::class.java)
            .single()
        val objectMapper = jacksonObjectMapper()
        val written = objectMapper.readTree(payload) as ObjectNode
        val fixtureJson = Contracts.fixture("product-events/v1/$fixture.json")
        val expected = objectMapper.readTree(fixtureJson) as ObjectNode
        written.remove("eventId").asString().length shouldBe EVENT_ID_LENGTH
        expected.remove("eventId")
        written shouldBe expected
    }

    companion object {
        const val EVENT_ID_LENGTH = 36

        private fun optionSkus(productStatus: ProductStatus): List<Sku> {
            return listOf(
                sku(
                    id = 9001,
                    firstOptionValue = "빨강",
                    secondOptionValue = "M",
                    price = 299_000,
                    availableQuantity = 12,
                    status = SkuStatus.ON_SALE,
                    productStatus = productStatus,
                ),
                sku(
                    id = 9002,
                    firstOptionValue = "파랑",
                    secondOptionValue = "L",
                    price = 309_000,
                    availableQuantity = 12,
                    status = SkuStatus.SUSPENDED,
                    productStatus = productStatus,
                ),
                sku(
                    id = 9003,
                    firstOptionValue = "초록",
                    secondOptionValue = "S",
                    price = 289_000,
                    availableQuantity = 12,
                    status = SkuStatus.DELETED,
                    productStatus = productStatus,
                ),
            )
        }

        @JvmStatic
        fun events(): List<Arguments> {
            val optionNames = listOf("색상", "사이즈")
            val defaultSku =
                sku(
                    id = 9001,
                    firstOptionValue = "",
                    secondOptionValue = "",
                    price = 299_000,
                    availableQuantity = 12,
                    status = SkuStatus.ON_SALE,
                    productStatus = ProductStatus.ON_SALE,
                )
            return listOf(
                Arguments.of(
                    "PRODUCT_CREATED",
                    ProductEvent.Created(
                        ProductSnapshot(
                            product = product(
                                name = "애플워치 SE 44mm",
                                optionNames = emptyList(),
                                status = ProductStatus.ON_SALE,
                                version = 1,
                            ),
                            skus = listOf(defaultSku),
                        ),
                    ),
                ),
                Arguments.of(
                    "PRODUCT_UPDATED",
                    ProductEvent.Updated(
                        ProductSnapshot(
                            product = product(
                                name = "애플워치 SE 44mm",
                                optionNames = optionNames,
                                status = ProductStatus.ON_SALE,
                                version = 7,
                            ),
                            skus = optionSkus(ProductStatus.ON_SALE),
                        ),
                    ),
                ),
                Arguments.of(
                    "PRODUCT_DELETED",
                    ProductEvent.Deleted(
                        ProductSnapshot(
                            product = product(
                                name = "애플워치 SE 44mm",
                                optionNames = optionNames,
                                status = ProductStatus.DELETED,
                                version = 8,
                            ),
                            skus = optionSkus(ProductStatus.DELETED),
                        ),
                    ),
                ),
            )
        }
    }
}
