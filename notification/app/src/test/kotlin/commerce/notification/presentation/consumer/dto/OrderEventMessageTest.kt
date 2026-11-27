package commerce.notification.presentation.consumer.dto

import commerce.notification.application.exception.InvalidOrderEventMessageException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class OrderEventMessageTest :
    DescribeSpec({
        fun message(
            type: String,
            eventId: String = "00000000-0000-0000-0000-000000000001",
        ): OrderEventMessage {
            return OrderEventMessage(
                eventId = eventId,
                type = type,
                orderId = 7,
                userId = 1,
                occurredAt = "2026-11-26T00:00:00Z",
            )
        }

        describe("사건 ID 길이") {
            it("수신함 event_id 컬럼(36자)보다 긴 ID는 잘린 ID로 중복 제거하지 않게 거절한다") {
                shouldThrow<InvalidOrderEventMessageException> {
                    message(
                        type = "PAID",
                        eventId = "00000000-0000-0000-0000-000000000001-retry",
                    ).toCommand()
                }
            }
        }

        describe("사건 종류 길이") {
            it("수신함 type 컬럼(40자)보다 긴 사건은 잘라 넣지 않고 거절한다") {
                shouldThrow<InvalidOrderEventMessageException> {
                    message("X".repeat(OrderEventMessage.TYPE_MAX_LENGTH + 1)).toCommand()
                }
            }
            it("40자까지는 받는다") {
                val type = "X".repeat(OrderEventMessage.TYPE_MAX_LENGTH)
                message(type).toCommand().type shouldBe type
            }
        }
    })
