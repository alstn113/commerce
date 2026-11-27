package com.daon.commerce.notification.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.time.Instant

class MessageTemplatesTest :
    DescribeSpec({
        fun event(
            type: String,
            detail: OrderEventDetail?,
        ): OrderEvent {
            return OrderEvent(
                eventId = "e",
                type = type,
                orderId = 7,
                userId = 1,
                occurredAt = Instant.EPOCH,
                detail = detail,
            )
        }

        describe("알림 문구") {
            it("결제 완료는 결제 금액을 담는다") {
                MessageTemplates.of(event("ORDER_PAID", OrderEventDetail.Paid(17_000))) shouldContain "17000원"
            }
            it("보상 쿠폰은 받은 만료 시각을 그대로 담는다") {
                val detail = OrderEventDetail.CouponCompensated(Instant.parse("2026-12-27T00:00:00Z"))
                MessageTemplates.of(event("COUPON_COMPENSATED", detail)) shouldContain "2026-12-27T00:00:00Z까지"
            }
            it("모르는 사건은 알림을 만들지 않는다") {
                MessageTemplates.of(event("SOMETHING_NEW", null)) shouldBe null
            }
        }
    })
