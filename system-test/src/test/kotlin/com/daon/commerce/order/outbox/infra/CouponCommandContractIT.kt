package com.daon.commerce.order.outbox.infra

import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.MessageSignature
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.TopicReader
import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class CouponCommandContractIT : AbstractIntegrationTest() {
    @Autowired lateinit var couponOutboxRepository: CouponOutboxRepository

    @ParameterizedTest(name = "{0}")
    @MethodSource("commands")
    fun `주문이 발행하는 명령은 v1 fixture와 같은 JSON이고 토픽과 키와 본문에 대한 서명 헤더를 싣는다`(
        fixture: String,
        command: CouponCommand,
    ) {
        val objectMapper = jacksonObjectMapper()
        val expected = checkNotNull(
            javaClass.getResource("/contracts/coupon-usage-commands/v1/$fixture.json"),
        ).readText()
        val commandId = objectMapper.readTree(expected)["commandId"].asLong()
        orderDatabase.sql("ALTER TABLE outbox AUTO_INCREMENT = $commandId").update()
        couponOutboxRepository.enqueue(
            orderId = FIXTURE_ORDER_ID,
            usageId = FIXTURE_USAGE_ID,
            command = command,
            now = TestClock.instant(),
        )

        TopicReader(COMMANDS_TOPIC).use { commands ->
            relayCouponCommandsService() shouldBe 1

            val record = commands.recordsOf(FIXTURE_ORDER_ID.toString(), count = 1).single()

            objectMapper.readTree(record.value()) shouldBe objectMapper.readTree(expected)
            record.key() shouldBe FIXTURE_ORDER_ID.toString()
            String(checkNotNull(record.headers().lastHeader(MessageSignature.HEADER)).value(), Charsets.UTF_8) shouldBe
                MessageSignature.of(
                    secret = Env.internalServiceToken,
                    topic = COMMANDS_TOPIC,
                    key = record.key(),
                    value = record.value(),
                )
        }
        eventually {
            outboxCount("SENDING") shouldBe 0
        }
    }

    companion object {
        private const val COMMANDS_TOPIC = "coupon-usage-commands"
        private const val FIXTURE_ORDER_ID = 55L
        private const val FIXTURE_USAGE_ID = "c4b1e1b0-7c53-4a3a-8d0e-0f6f4a5b2c11_9"

        @JvmStatic
        fun commands(): List<Arguments> {
            return listOf(
                Arguments.of("CONFIRM", CouponCommand.Confirm(discountAmount = 3_000)),
                Arguments.of("RELEASE", CouponCommand.Release(reason = ReleaseReason.PAYMENT_FAILED)),
                Arguments.of(
                    "RESTORE",
                    CouponCommand.Restore(
                        cancelCompletedAt = Instant.parse("2026-11-27T01:02:03.456Z"),
                        fault = CancelFault.CUSTOMER,
                    ),
                ),
                Arguments.of(
                    "RESTORE-SELLER",
                    CouponCommand.Restore(
                        cancelCompletedAt = Instant.parse("2026-12-27T01:02:03.456Z"),
                        fault = CancelFault.SELLER,
                    ),
                ),
            )
        }
    }
}
