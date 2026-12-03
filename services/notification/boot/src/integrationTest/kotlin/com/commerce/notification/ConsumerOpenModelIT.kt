package com.commerce.notification

import com.commerce.notification.presentation.consumer.dto.OrderEventMessage
import com.commerce.support.Contracts
import io.kotest.assertions.throwables.shouldNotThrowAny
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.ObjectMapper

class ConsumerOpenModelIT : NotificationIntegrationTest() {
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
                Arguments.of("order-events/v1/ORDER_PAID.json", OrderEventMessage::class.java),
                Arguments.of("order-events/v1/ORDER_PARTIALLY_CANCELED.json", OrderEventMessage::class.java),
                Arguments.of("order-events/v1/ORDER_CANCELED.json", OrderEventMessage::class.java),
                Arguments.of("order-events/v1/PAYMENT_FAILED.json", OrderEventMessage::class.java),
                Arguments.of("order-events/v1/ORDER_EXPIRED.json", OrderEventMessage::class.java),
                Arguments.of("order-events/v1/COUPON_COMPENSATED.json", OrderEventMessage::class.java),
            )
        }
    }
}
