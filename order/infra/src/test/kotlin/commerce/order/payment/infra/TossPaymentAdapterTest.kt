package commerce.order.payment.infra

import commerce.order.payment.domain.PaymentOutcome
import commerce.order.payment.infra.toss.PgTimeoutException
import commerce.order.payment.infra.toss.TossApiException
import commerce.order.payment.infra.toss.TossPaymentAdapter
import commerce.order.payment.infra.toss.TossPaymentsClient
import commerce.order.payment.infra.toss.dto.TossPayment
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

/** 토스 응답 → 사가의 세 갈래(문서 59 §6 매핑). 토스 코드를 아는 곳이 어댑터뿐이라 여기서만 확인합니다. */
class TossPaymentAdapterTest : DescribeSpec({
    val toss = mockk<TossPaymentsClient>()
    val adapter = TossPaymentAdapter(toss)
    fun payment(status: String) = TossPayment("pk", "a1", status, 1_000, 1_000)

    describe("confirm") {
        it("멱등키로 시도 ID를 넣고 DONE이면 승인으로 본다") {
            every { toss.confirm("pk", "a1", 1_000, "a1") } returns payment("DONE")
            adapter.confirm("pk", "a1", 1_000) shouldBe PaymentOutcome.APPROVED
            verify { toss.confirm("pk", "a1", 1_000, idempotencyKey = "a1") }
        }
        it("돈이 안 나간 것이 확실한 코드만 최종 실패로 본다") {
            listOf("REJECT_CARD_PAYMENT" to 403, "REJECT_CARD_COMPANY" to 403, "INVALID_REJECT_CARD" to 400, "NOT_FOUND_PAYMENT_SESSION" to 404).forEach { (code, status) ->
                every { toss.confirm(any(), any(), any(), any()) } throws TossApiException(status, code)
                adapter.confirm("pk", "a1", 1_000) shouldBe PaymentOutcome.DECLINED
            }
        }
        it("그 밖의 오류와 타임아웃은 결과 불명으로 본다") {
            // 카드사 오류는 카드사가 실제로 승인했을 수 있어 결과 불명
            listOf("ALREADY_PROCESSED_PAYMENT" to 400, "IDEMPOTENT_REQUEST_PROCESSING" to 409, "PROVIDER_ERROR" to 400, "FAILED_INTERNAL_SYSTEM_PROCESSING" to 500,
                "FAILED_CARD_COMPANY_RESPONSE" to 500, "CARD_PROCESSING_ERROR" to 400, "FAILED_PAYMENT_INTERNAL_SYSTEM_PROCESSING" to 500, "UNKNOWN_PAYMENT_ERROR" to 500)
                .forEach { (code, status) ->
                    every { toss.confirm(any(), any(), any(), any()) } throws TossApiException(status, code)
                    adapter.confirm("pk", "a1", 1_000) shouldBe PaymentOutcome.UNKNOWN
                }
            every { toss.confirm(any(), any(), any(), any()) } throws PgTimeoutException()
            adapter.confirm("pk", "a1", 1_000) shouldBe PaymentOutcome.UNKNOWN
        }
    }

    describe("조회 상태") {
        it("DONE·취소됨은 승인됐었음, ABORTED·EXPIRED는 최종 실패, 그 밖은 아직 승인 전이다") {
            mapOf("DONE" to PaymentOutcome.APPROVED, "PARTIAL_CANCELED" to PaymentOutcome.APPROVED, "CANCELED" to PaymentOutcome.APPROVED,
                "ABORTED" to PaymentOutcome.DECLINED, "EXPIRED" to PaymentOutcome.DECLINED, "IN_PROGRESS" to null, "READY" to null)
                .forEach { (status, expected) ->
                    every { toss.getByOrderId("a1") } returns payment(status)
                    adapter.outcomeOf("a1") shouldBe expected
                }
            every { toss.getByOrderId("a1") } returns null
            adapter.outcomeOf("a1") shouldBe null
        }
    }
})
