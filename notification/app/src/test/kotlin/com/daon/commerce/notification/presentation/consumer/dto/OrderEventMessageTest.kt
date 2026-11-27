package com.daon.commerce.notification.presentation.consumer.dto

import com.daon.commerce.notification.application.exception.InvalidOrderEventMessageException
import com.daon.commerce.notification.domain.OrderEventDetail
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.time.Instant

class OrderEventMessageTest :
    DescribeSpec({
        val jsonMapper = JsonMapper.builder().findAndAddModules().build()

        fun read(
            type: String,
            data: String,
            eventId: String = "00000000-0000-0000-0000-000000000001",
        ): OrderEventMessage {
            val json = """
                {"eventId":"$eventId","type":"$type","orderId":7,"userId":1,
                 "occurredAt":"2026-11-26T00:00:00Z","data":$data}
            """
            return jsonMapper.readValue(json, OrderEventMessage::class.java)
        }

        describe("사건 data") {
            it("주문이 보내는 사건마다 종류에 맞는 값으로 읽는다") {
                read(type = "ORDER_PAID", data = """{"paidAmount":17000,"discountAmount":3000}""")
                    .toCommand().detail shouldBe OrderEventDetail.Paid(17_000)
                read(type = "PAYMENT_FAILED", data = "{}")
                    .toCommand().detail shouldBe OrderEventDetail.PaymentFailed
                read(type = "ORDER_PARTIALLY_CANCELED", data = """{"refundAmount":5000,"canceledUnits":1}""")
                    .toCommand().detail shouldBe OrderEventDetail.PartiallyCanceled(5_000)
                read(type = "ORDER_CANCELED", data = """{"refundAmount":9000,"reason":"CUSTOMER"}""")
                    .toCommand().detail shouldBe OrderEventDetail.Canceled(9_000)
                read(type = "ORDER_EXPIRED", data = """{"reason":"SUPERSEDED"}""")
                    .toCommand().detail shouldBe OrderEventDetail.Expired
                val expiresAt = Instant.parse("2026-12-27T00:00:00Z")
                read(type = "COUPON_COMPENSATED", data = """{"couponId":3,"expiresAt":"$expiresAt"}""")
                    .toCommand().detail shouldBe OrderEventDetail.CouponCompensated(expiresAt)
            }
            it("금액 키가 없으면 0원으로 채우지 않고 잘못된 메시지로 거절한다") {
                shouldThrow<JacksonException> { read(type = "ORDER_PAID", data = """{"discountAmount":0}""") }
            }
            it("보상 쿠폰의 만료 시각이 비어 있으면 거절한다") {
                shouldThrow<JacksonException> {
                    read(type = "COUPON_COMPENSATED", data = """{"couponId":3,"expiresAt":null}""")
                }
            }
            it("모르는 사건은 data를 읽지 않고 받아 둔다") {
                val command = read(type = "SOMETHING_NEW", data = """{"anything":1}""").toCommand()
                command.type shouldBe "SOMETHING_NEW"
                command.detail shouldBe null
            }
        }

        describe("사건 ID 길이") {
            it("수신함 event_id 컬럼(36자)보다 긴 ID는 잘린 ID로 중복 제거하지 않게 거절한다") {
                shouldThrow<InvalidOrderEventMessageException> {
                    read(
                        type = "ORDER_EXPIRED",
                        data = "{}",
                        eventId = "00000000-0000-0000-0000-000000000001-retry",
                    ).toCommand()
                }
            }
        }

        describe("사건 종류 길이") {
            it("수신함 type 컬럼(40자)보다 긴 사건은 잘라 넣지 않고 거절한다") {
                shouldThrow<InvalidOrderEventMessageException> {
                    read(type = "X".repeat(OrderEventMessage.TYPE_MAX_LENGTH + 1), data = "{}").toCommand()
                }
            }
            it("40자까지는 받는다") {
                val type = "X".repeat(OrderEventMessage.TYPE_MAX_LENGTH)
                read(type = type, data = "{}").toCommand().type shouldBe type
            }
        }
    })
