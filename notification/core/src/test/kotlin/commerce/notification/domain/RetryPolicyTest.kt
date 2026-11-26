package commerce.notification.domain

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.time.Duration
import java.time.Instant

class RetryPolicyTest : DescribeSpec({
    describe("발송 실패 뒤") {
        it("한도 직전까지는 다시 시도하고 한도에 닿으면 DEAD로 옮긴다") {
            RetryPolicy.afterFailure(attemptsSoFar = 3, maxAttempts = 5) shouldBe NotificationStatus.PENDING
            RetryPolicy.afterFailure(attemptsSoFar = 4, maxAttempts = 5) shouldBe NotificationStatus.DEAD
        }
        it("간격을 두 배씩 늘리고 64초에서 멈춘다") {
            (0..8).map { RetryPolicy.backoff(it) } shouldBe listOf(1L, 2, 4, 8, 16, 32, 64, 64, 64).map { Duration.ofSeconds(it) }
        }
    }
})

class MessageTemplatesTest : DescribeSpec({
    fun event(type: String, data: Map<String, Any?> = emptyMap()) = OrderEvent("e", type, 7, 1, Instant.EPOCH, data)

    describe("알림 문구") {
        it("결제 완료는 결제 금액을 담는다") { MessageTemplates.of(event("ORDER_PAID", mapOf("paidAmount" to 17_000)))!! shouldContain "17000원" }
        it("모르는 사건은 알림을 만들지 않는다") { MessageTemplates.of(event("SOMETHING_NEW")) shouldBe null }
    }
})
