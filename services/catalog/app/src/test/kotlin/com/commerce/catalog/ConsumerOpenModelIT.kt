package com.commerce.catalog

import com.commerce.catalog.indexing.presentation.consumer.dto.ProductEventMessage
import com.commerce.catalog.ranking.presentation.consumer.dto.OrderSaleMessage
import com.commerce.support.Contracts
import io.kotest.assertions.throwables.shouldNotThrowAny
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.ObjectMapper

class ConsumerOpenModelIT : CatalogIntegrationTest() {
    @Autowired lateinit var objectMapper: ObjectMapper

    @ParameterizedTest(name = "{0}")
    @MethodSource("messages")
    fun `소비자는 모든 객체에 모르는 필드가 더해져도 읽는다`(fixture: String, messageType: Class<*>) {
        val json = Contracts.withUnknownFields(fixture)

        shouldNotThrowAny { objectMapper.readValue(json, messageType) }
    }

    companion object {
        @JvmStatic
        fun messages(): List<Arguments> {
            return listOf(
                Arguments.of("order-events/v1/ORDER_PAID.json", OrderSaleMessage::class.java),
                Arguments.of("order-events/v1/ORDER_PARTIALLY_CANCELED.json", OrderSaleMessage::class.java),
                Arguments.of("order-events/v1/ORDER_CANCELED.json", OrderSaleMessage::class.java),
                Arguments.of("product-events/v1/PRODUCT_UPDATED.json", ProductEventMessage::class.java),
            )
        }
    }
}
