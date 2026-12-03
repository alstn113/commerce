package com.commerce.order

import com.commerce.order.payment.presentation.consumer.dto.UsageResultMessage
import com.commerce.support.Contracts
import io.kotest.assertions.throwables.shouldNotThrowAny
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.ObjectMapper

class ConsumerOpenModelIT : OrderIntegrationTest() {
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
                Arguments.of("coupon-usage-results/v1/CONFIRM-CONFIRMED.json", UsageResultMessage::class.java),
                Arguments.of("coupon-usage-results/v1/RESTORE-COMPENSATED.json", UsageResultMessage::class.java),
            )
        }
    }
}
