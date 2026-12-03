package com.commerce.coupon

import com.commerce.coupon.firstcome.presentation.consumer.dto.IssueRequestMessage
import com.commerce.coupon.usage.presentation.consumer.dto.UsageCommandMessage
import com.commerce.support.Contracts
import io.kotest.assertions.throwables.shouldNotThrowAny
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.ObjectMapper

class ConsumerOpenModelIT : CouponIntegrationTest() {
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
                Arguments.of("coupon-usage-commands/v1/CONFIRM.json", UsageCommandMessage::class.java),
                Arguments.of("coupon-usage-commands/v1/RELEASE.json", UsageCommandMessage::class.java),
                Arguments.of("coupon-usage-commands/v1/RESTORE.json", UsageCommandMessage::class.java),
                Arguments.of("coupon-issue-requests/v1/ISSUE_REQUEST.json", IssueRequestMessage::class.java),
            )
        }
    }
}
