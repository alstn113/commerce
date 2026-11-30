package com.commerce.catalog.ranking.presentation.consumer.dto

import com.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.commerce.catalog.ranking.domain.SaleDirection
import com.commerce.catalog.ranking.domain.SoldItem
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant

class OrderSaleMessageTest :
    DescribeSpec({
        val objectMapper = jacksonObjectMapper()

        fun messageOf(
            type: String,
            data: String,
            eventId: String = "00000000-0000-0000-0000-000000000000",
            schemaVersion: Int = 1,
        ): OrderSaleMessage {
            val json =
                """{"schemaVersion":$schemaVersion,"type":"$type","eventId":"$eventId","orderId":1,"userId":7,""" +
                    """"occurredAt":"2026-11-27T01:02:03.456Z","data":$data}"""
            return objectMapper.readValue(json, OrderSaleMessage::class.java)
        }

        val paidData =
            """{"paidAmount":1,"discountAmount":0,"paidAt":"2026-11-27T01:02:03.456Z",""" +
                """"items":[{"productId":101,"quantity":2}]}"""

        describe("주문 판매 메시지") {
            it("결제 사건은 판매 방향과 결제 시각과 품목으로 바꾼다") {
                val command = messageOf("ORDER_PAID", paidData).toCommand()!!

                command.direction shouldBe SaleDirection.SOLD
                command.paidAt shouldBe Instant.parse("2026-11-27T01:02:03.456Z")
                command.items shouldBe listOf(SoldItem(productId = 101, quantity = 2))
            }

            it("부분 취소와 전체 취소는 취소 방향으로 바꾼다") {
                messageOf("ORDER_PARTIALLY_CANCELED", paidData).toCommand()!!.direction shouldBe SaleDirection.CANCELED
                messageOf("ORDER_CANCELED", paidData).toCommand()!!.direction shouldBe SaleDirection.CANCELED
            }

            it("판매와 상관없는 사건은 명령으로 바꾸지 않는다") {
                messageOf("ORDER_EXPIRED", "{}").toCommand() shouldBe null
                messageOf("PAYMENT_FAILED", "{}").toCommand() shouldBe null
                messageOf(
                    "COUPON_COMPENSATED",
                    """{"couponId":42,"expiresAt":"2026-12-27T01:02:03Z"}""",
                ).toCommand() shouldBe
                    null
                messageOf("ORDER_SOMETHING_NEW", """{"anything":1}""").toCommand() shouldBe null
            }

            it("옛 형태 사건은 결제 시각과 품목이 없는 명령이 된다") {
                val command = messageOf("ORDER_PAID", """{"paidAmount":17000,"discountAmount":3000}""").toCommand()!!

                command.paidAt shouldBe null
                command.items shouldBe null
            }

            it("모르는 필드가 섞여 있어도 읽는다") {
                val data = """{"paidAt":"2026-11-27T01:02:03Z","items":[{"productId":1,"quantity":1,"x":1}],"y":2}"""

                messageOf("ORDER_PAID", data).toCommand()!!.items shouldBe listOf(SoldItem(1, 1))
            }

            it("값이 범위를 벗어난 품목은 잘못된 사건으로 거절한다") {
                listOf(
                    """{"paidAt":"2026-11-27T01:02:03Z","items":[{"productId":0,"quantity":1}]}""",
                    """{"paidAt":"2026-11-27T01:02:03Z","items":[{"productId":1,"quantity":0}]}""",
                    """{"paidAt":"2026-11-27T01:02:03Z","items":[{"productId":1,"quantity":100001}]}""",
                    """{"paidAt":"2026-11-27T01:02:03Z","items":[{"productId":1,"quantity":-3}]}""",
                ).forEach { data ->
                    shouldThrow<InvalidOrderSaleException> { messageOf("ORDER_PAID", data).toCommand() }
                }
            }

            it("지원하지 않는 schemaVersion은 판매와 상관없는 사건이어도 거절한다") {
                shouldThrow<InvalidOrderSaleException> {
                    messageOf("ORDER_PAID", paidData, schemaVersion = 2).toCommand()
                }
                shouldThrow<InvalidOrderSaleException> {
                    messageOf("ORDER_EXPIRED", "{}", schemaVersion = 2).toCommand()
                }
            }

            it("품목이 500개를 넘거나 사건 ID가 36자를 넘으면 거절한다") {
                val manyItems = (1..501).joinToString(",") { """{"productId":$it,"quantity":1}""" }

                shouldThrow<InvalidOrderSaleException> {
                    messageOf("ORDER_PAID", """{"paidAt":"2026-11-27T01:02:03Z","items":[$manyItems]}""").toCommand()
                }
                shouldThrow<InvalidOrderSaleException> {
                    messageOf("ORDER_PAID", paidData, eventId = "x".repeat(37)).toCommand()
                }
            }
        }
    })
