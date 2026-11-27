package com.daon.commerce.order.outbox.infra

import com.daon.commerce.order.outbox.application.port.OrderEventRepository
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.outbox.domain.event.OrderEventItem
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
        private val PAID_AT = Instant.parse("2026-11-27T01:02:03.456Z")

        @JvmStatic
        fun events(): List<Arguments> {
            return listOf(
                Arguments.of(
                    "ORDER_PAID",
                    OrderEvent.Paid(
                        paidAmount = 17_000,
                        discountAmount = 3_000,
                        paidAt = PAID_AT,
                        items = listOf(
                            OrderEventItem(productId = 101, quantity = 2),
                            OrderEventItem(productId = 205, quantity = 1),
                        ),
                    ),
                ),
                Arguments.of(
                    "ORDER_PAID-items-omitted",
                    OrderEvent.Paid(
                        paidAmount = 17_000,
                        discountAmount = 3_000,
                        paidAt = PAID_AT,
                        items = null,
                    ),
                ),
                Arguments.of("PAYMENT_FAILED", OrderEvent.PaymentFailed),
                Arguments.of(
                    "ORDER_PARTIALLY_CANCELED",
                    OrderEvent.PartiallyCanceled(
                        refundAmount = 5_000,
                        canceledUnits = 2,
                        paidAt = PAID_AT,
                        items = listOf(OrderEventItem(productId = 101, quantity = 2)),
                    ),
                ),
                Arguments.of(
                    "ORDER_CANCELED",
                    OrderEvent.Canceled(
                        refundAmount = 17_000,
                        reason = "CUSTOMER",
                        paidAt = PAID_AT,
                        items = listOf(OrderEventItem(productId = 205, quantity = 1)),
                    ),
                ),
                Arguments.of(
                    "ORDER_CANCELED-paid-at-unknown",
                    OrderEvent.Canceled(
                        refundAmount = 17_000,
                        reason = "CUSTOMER",
                        paidAt = null,
                        items = listOf(OrderEventItem(productId = 205, quantity = 1)),
                    ),
                ),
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
