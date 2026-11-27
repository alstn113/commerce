package com.daon.commerce.order.outbox.infra

import com.daon.commerce.order.outbox.application.port.OrderEventRepository
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.system.support.AbstractIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class OrderEventContractIT : AbstractIntegrationTest() {
    @Autowired lateinit var orderEventRepository: OrderEventRepository

    @ParameterizedTest(name = "{0}")
    @MethodSource("events")
    fun `주문 사건 JSON은 v1 fixture와 같다`(
        fixture: String,
        event: OrderEvent,
    ) {
        orderEventRepository.record(
            orderId = 1,
            userId = 7,
            event = event,
            occurredAt = Instant.parse("2026-11-27T01:02:03.456Z"),
        )
        val payload = orderDatabase
            .sql("SELECT payload FROM order_events")
            .query(String::class.java)
            .single()
        val objectMapper = jacksonObjectMapper()
        val written = objectMapper.readTree(payload) as ObjectNode
        val fixtureJson = checkNotNull(javaClass.getResource("/contracts/order-events/v1/$fixture.json")).readText()
        val expected = objectMapper.readTree(fixtureJson) as ObjectNode
        written.remove("eventId").asString().length shouldBe EVENT_ID_LENGTH
        expected.remove("eventId")
        written shouldBe expected
    }

    companion object {
        const val EVENT_ID_LENGTH = 36

        @JvmStatic
        fun events(): List<Arguments> {
            return listOf(
                Arguments.of("ORDER_PAID", OrderEvent.Paid(paidAmount = 17_000, discountAmount = 3_000)),
                Arguments.of("PAYMENT_FAILED", OrderEvent.PaymentFailed),
                Arguments.of(
                    "ORDER_PARTIALLY_CANCELED",
                    OrderEvent.PartiallyCanceled(refundAmount = 5_000, canceledUnits = 2),
                ),
                Arguments.of("ORDER_CANCELED", OrderEvent.Canceled(refundAmount = 17_000, reason = "CUSTOMER")),
                Arguments.of("ORDER_EXPIRED", OrderEvent.Expired),
                Arguments.of("ORDER_EXPIRED-superseded", OrderEvent.Superseded),
                Arguments.of(
                    "COUPON_COMPENSATED",
                    OrderEvent.CouponCompensated(couponId = 42, expiresAt = "2026-12-27T01:02:03Z"),
                ),
            )
        }
    }
}
