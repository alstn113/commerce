package com.daon.commerce.order.product.infra

import com.daon.commerce.order.product.application.port.ProductEventRepository
import com.daon.commerce.order.product.domain.Product
import com.daon.commerce.order.product.domain.ProductStatus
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
    fun `상품 사건 JSON은 v1 fixture와 같다`(
        fixture: String,
        event: ProductEvent,
    ) {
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

        private fun product(
            version: Long,
            status: ProductStatus,
        ): Product {
            return Product(
                id = 42,
                name = "애플워치 SE 44mm",
                category = "cat-017",
                price = 299_000,
                stock = 12,
                status = status,
                version = version,
            )
        }

        @JvmStatic
        fun events(): List<Arguments> {
            return listOf(
                Arguments.of("PRODUCT_CREATED", ProductEvent.Created(product(1, ProductStatus.ON_SALE))),
                Arguments.of("PRODUCT_UPDATED", ProductEvent.Updated(product(7, ProductStatus.ON_SALE))),
                Arguments.of("PRODUCT_DELETED", ProductEvent.Deleted(product(8, ProductStatus.DELETED))),
            )
        }
    }
}
