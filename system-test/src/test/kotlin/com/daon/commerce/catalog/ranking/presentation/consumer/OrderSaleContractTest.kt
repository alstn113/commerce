package com.daon.commerce.catalog.ranking.presentation.consumer

import com.daon.commerce.catalog.ranking.application.dto.ApplyOrderEventCommand
import com.daon.commerce.catalog.ranking.domain.SaleDirection
import com.daon.commerce.catalog.ranking.domain.SoldItem
import com.daon.commerce.catalog.ranking.presentation.consumer.dto.OrderSaleMessage
import io.kotest.matchers.shouldBe
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class OrderSaleContractTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    fun `order-events v1 fixture는 랭킹 명령으로 읽거나 건너뛴다`(
        fixture: String,
        expected: ApplyOrderEventCommand?,
    ) {
        val json = checkNotNull(javaClass.getResource("/contracts/order-events/v1/$fixture.json")).readText()

        val command = jacksonObjectMapper().readValue(json, OrderSaleMessage::class.java).toCommand()

        command shouldBe expected
    }

    companion object {
        private const val EVENT_ID = "00000000-0000-0000-0000-000000000000"
        private val PAID_AT = Instant.parse("2026-11-27T01:02:03.456Z")

        private fun commandOf(
            direction: SaleDirection,
            paidAt: Instant?,
            items: List<SoldItem>?,
        ): ApplyOrderEventCommand {
            return ApplyOrderEventCommand(
                eventId = EVENT_ID,
                direction = direction,
                paidAt = paidAt,
                items = items,
            )
        }

        @JvmStatic
        fun fixtures(): List<Arguments> {
            val rangedItems = listOf(SoldItem(productId = 101, quantity = 2), SoldItem(productId = 205, quantity = 1))
            val canceledItems = listOf(SoldItem(productId = 205, quantity = 1))
            return listOf(
                Arguments.of("ORDER_PAID", commandOf(SaleDirection.SOLD, PAID_AT, rangedItems)),
                Arguments.of(
                    "ORDER_PARTIALLY_CANCELED",
                    commandOf(SaleDirection.CANCELED, PAID_AT, listOf(SoldItem(productId = 101, quantity = 2))),
                ),
                Arguments.of("ORDER_CANCELED", commandOf(SaleDirection.CANCELED, PAID_AT, canceledItems)),
                Arguments.of("ORDER_CANCELED-paid-at-unknown", commandOf(SaleDirection.CANCELED, null, canceledItems)),
                Arguments.of("ORDER_PAID-items-omitted", commandOf(SaleDirection.SOLD, PAID_AT, null)),
                Arguments.of("legacy/ORDER_PAID", commandOf(SaleDirection.SOLD, null, null)),
                Arguments.of("legacy/ORDER_PARTIALLY_CANCELED", commandOf(SaleDirection.CANCELED, null, null)),
                Arguments.of("legacy/ORDER_CANCELED", commandOf(SaleDirection.CANCELED, null, null)),
                Arguments.of("ORDER_EXPIRED", null),
                Arguments.of("ORDER_EXPIRED-superseded", null),
                Arguments.of("PAYMENT_FAILED", null),
                Arguments.of("COUPON_COMPENSATED", null),
            )
        }
    }
}
