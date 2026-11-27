package commerce.notification.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.time.Instant

class MessageTemplatesTest :
    DescribeSpec({
        fun event(
            type: String,
            data: Map<String, Any?> = emptyMap(),
        ): OrderEvent {
            return OrderEvent(
                eventId = "e",
                type = type,
                orderId = 7,
                userId = 1,
                occurredAt = Instant.EPOCH,
                data = data,
            )
        }

        describe("알림 문구") {
            it("결제 완료는 결제 금액을 담는다") {
                MessageTemplates.of(event("ORDER_PAID", mapOf("paidAmount" to 17_000))) shouldContain "17000원"
            }
            it("모르는 사건은 알림을 만들지 않는다") {
                MessageTemplates.of(event("SOMETHING_NEW")) shouldBe null
            }
        }
    })
