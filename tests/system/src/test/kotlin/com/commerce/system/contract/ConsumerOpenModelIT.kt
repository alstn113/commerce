package com.commerce.system.contract

import com.commerce.catalog.indexing.presentation.consumer.dto.ProductEventMessage
import com.commerce.catalog.ranking.presentation.consumer.dto.OrderSaleMessage
import com.commerce.coupon.usage.presentation.consumer.dto.UsageCommandMessage
import com.commerce.notification.presentation.consumer.dto.OrderEventMessage
import com.commerce.order.payment.presentation.consumer.dto.UsageResultMessage
import com.commerce.system.support.AbstractApiTest
import com.commerce.system.support.CatalogApiEnv
import com.commerce.system.support.Env
import io.kotest.assertions.throwables.shouldNotThrowAny
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode

class ConsumerOpenModelIT : AbstractApiTest() {
    @Autowired lateinit var orderObjectMapper: ObjectMapper

    @ParameterizedTest(name = "{0} <- {1}")
    @MethodSource("consumers")
    fun `소비자는 모든 객체에 모르는 필드가 더해져도 읽는다`(consumer: String, fixture: String, messageType: Class<*>) {
        val resource = checkNotNull(ConsumerOpenModelIT::class.java.getResource("/contracts/$fixture"))
        val json = orderObjectMapper.readTree(resource.readText())
        addUnknownFields(json)

        shouldNotThrowAny { mapperOf(consumer).readValue(json.toString(), messageType) }
    }

    private fun mapperOf(consumer: String): ObjectMapper {
        return when (consumer) {
            "notification" -> Env.notificationApp.getBean(ObjectMapper::class.java)
            "coupon" -> Env.couponApp.getBean(ObjectMapper::class.java)
            "catalog" -> CatalogApiEnv.app.getBean(ObjectMapper::class.java)
            "order" -> orderObjectMapper
            else -> error("알 수 없는 소비자: $consumer")
        }
    }

    private fun addUnknownFields(node: JsonNode) {
        if (node is ObjectNode) {
            val children = node.values().toList()
            node.put("addedLater", "x")
            children.forEach { child -> addUnknownFields(child) }
            return
        }
        node.values().toList().forEach { child -> addUnknownFields(child) }
    }

    companion object {
        @JvmStatic
        fun consumers(): List<Arguments> {
            val orderEvents = listOf(
                "ORDER_PAID",
                "ORDER_PARTIALLY_CANCELED",
                "ORDER_CANCELED",
                "PAYMENT_FAILED",
                "ORDER_EXPIRED",
                "COUPON_COMPENSATED",
            ).map { type -> "order-events/v1/$type.json" }
            val notification = orderEvents.map { fixture ->
                Arguments.of("notification", fixture, OrderEventMessage::class.java)
            }
            val ranking = orderEvents.take(3).map { fixture ->
                Arguments.of("catalog", fixture, OrderSaleMessage::class.java)
            }
            val commands = listOf("CONFIRM", "RELEASE", "RESTORE").map { type ->
                Arguments.of("coupon", "coupon-usage-commands/v1/$type.json", UsageCommandMessage::class.java)
            }
            val results = listOf("CONFIRM-CONFIRMED", "RESTORE-COMPENSATED").map { name ->
                Arguments.of("order", "coupon-usage-results/v1/$name.json", UsageResultMessage::class.java)
            }
            val products = listOf(
                Arguments.of("catalog", "product-events/v1/PRODUCT_UPDATED.json", ProductEventMessage::class.java),
            )
            return notification + ranking + commands + results + products
        }
    }
}
