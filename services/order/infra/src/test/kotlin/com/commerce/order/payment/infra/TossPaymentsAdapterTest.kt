package com.commerce.order.payment.infra

import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.infra.tosspayments.PgTimeoutException
import com.commerce.order.payment.infra.tosspayments.TossPaymentsAdapter
import com.commerce.order.payment.infra.tosspayments.TossPaymentsApiException
import com.commerce.order.payment.infra.tosspayments.TossPaymentsClient
import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class TossPaymentsAdapterTest :
    DescribeSpec({
        val tossPaymentsClient = mockk<TossPaymentsClient>()
        val tossPaymentAdapter = TossPaymentsAdapter(
            tossPaymentsClient = tossPaymentsClient,
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
        )

        fun payment(status: String): PaymentLookupResponse {
            return PaymentLookupResponse(
                paymentKey = "pk",
                orderId = "a1",
                status = status,
                totalAmount = 1_000,
                balanceAmount = 1_000,
            )
        }

        fun confirm(): PaymentOutcome {
            return tossPaymentAdapter.confirm(
                paymentKey = "pk",
                attemptId = "a1",
                amount = 1_000,
            )
        }

        fun failConfirm(exception: RuntimeException) {
            every {
                tossPaymentsClient.confirm(
                    paymentKey = any(),
                    orderId = any(),
                    amount = any(),
                    idempotencyKey = any(),
                )
            } throws exception
        }

        describe("confirm") {
            it("멱등키로 시도 ID를 넣고 DONE이면 승인으로 본다") {
                every {
                    tossPaymentsClient.confirm(
                        paymentKey = "pk",
                        orderId = "a1",
                        amount = 1_000,
                        idempotencyKey = "a1",
                    )
                } returns payment("DONE")
                confirm() shouldBe PaymentOutcome.APPROVED
                verify {
                    tossPaymentsClient.confirm(
                        paymentKey = "pk",
                        orderId = "a1",
                        amount = 1_000,
                        idempotencyKey = "a1",
                    )
                }
            }
            it("돈이 안 나간 것이 확실한 코드만 최종 실패로 본다") {
                listOf(
                    "REJECT_CARD_PAYMENT" to 403,
                    "REJECT_CARD_COMPANY" to 403,
                    "INVALID_REJECT_CARD" to 400,
                    "NOT_FOUND_PAYMENT_SESSION" to 404,
                ).forEach { (code, status) ->
                    failConfirm(TossPaymentsApiException(httpStatus = status, code = code))
                    confirm() shouldBe PaymentOutcome.DECLINED
                }
            }
            it("그 밖의 오류와 타임아웃은 결과 불명으로 본다") {
                listOf(
                    "ALREADY_PROCESSED_PAYMENT" to 400,
                    "IDEMPOTENT_REQUEST_PROCESSING" to 409,
                    "PROVIDER_ERROR" to 400,
                    "FAILED_INTERNAL_SYSTEM_PROCESSING" to 500,
                    "FAILED_CARD_COMPANY_RESPONSE" to 500,
                    "CARD_PROCESSING_ERROR" to 400,
                    "FAILED_PAYMENT_INTERNAL_SYSTEM_PROCESSING" to 500,
                    "UNKNOWN_PAYMENT_ERROR" to 500,
                ).forEach { (code, status) ->
                    failConfirm(TossPaymentsApiException(httpStatus = status, code = code))
                    confirm() shouldBe PaymentOutcome.UNKNOWN
                }
                failConfirm(PgTimeoutException())
                confirm() shouldBe PaymentOutcome.UNKNOWN
            }
        }

        describe("조회 상태") {
            it("DONE·취소됨은 승인됐었음, ABORTED·EXPIRED는 최종 실패, 그 밖은 아직 승인 전이다") {
                mapOf(
                    "DONE" to PaymentOutcome.APPROVED,
                    "PARTIAL_CANCELED" to PaymentOutcome.APPROVED,
                    "CANCELED" to PaymentOutcome.APPROVED,
                    "ABORTED" to PaymentOutcome.DECLINED,
                    "EXPIRED" to PaymentOutcome.DECLINED,
                    "IN_PROGRESS" to null,
                    "READY" to null,
                ).forEach { (status, expected) ->
                    every { tossPaymentsClient.getByPaymentKey("pk") } returns payment(status)
                    tossPaymentAdapter.outcomeOf(paymentKey = "pk", attemptId = "a1") shouldBe expected
                }
                every { tossPaymentsClient.getByPaymentKey("pk") } returns null
                tossPaymentAdapter.outcomeOf(paymentKey = "pk", attemptId = "a1") shouldBe null
            }

            it("paymentKey가 다른 주문의 결제를 가리키면 결과를 쓰지 않고 모름으로 본다") {
                every { tossPaymentsClient.getByPaymentKey("pk") } returns payment("DONE")
                tossPaymentAdapter.outcomeOf(paymentKey = "pk", attemptId = "other-attempt") shouldBe null
            }
        }
    })
