package com.commerce.order.payment.infra

import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.PgTransaction
import com.commerce.order.payment.infra.tosspayments.PgTimeoutException
import com.commerce.order.payment.infra.tosspayments.TossPaymentsAdapter
import com.commerce.order.payment.infra.tosspayments.TossPaymentsApiException
import com.commerce.order.payment.infra.tosspayments.TossPaymentsClient
import com.commerce.order.payment.infra.tosspayments.dto.PaymentLookupResponse
import com.commerce.order.payment.infra.tosspayments.dto.TransactionResponse
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant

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

        fun lookup(): PaymentOutcome? {
            return tossPaymentAdapter.outcomeOf(paymentKey = "pk", attemptId = "a1", amount = 1_000)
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
            it("이미 처리한 승인은 즉시 조회하고 조회 실패나 상충하는 결과는 보류한다") {
                listOf(400, 409).forEach { status ->
                    failConfirm(TossPaymentsApiException(status, "ALREADY_PROCESSED_PAYMENT"))
                    every { tossPaymentsClient.getByPaymentKey("pk") } returns payment("DONE")
                    confirm() shouldBe PaymentOutcome.APPROVED
                    every { tossPaymentsClient.getByPaymentKey("pk") } returns payment("EXPIRED")
                    confirm() shouldBe PaymentOutcome.UNKNOWN
                    every { tossPaymentsClient.getByPaymentKey("pk") } throws PgTimeoutException()
                    confirm() shouldBe PaymentOutcome.UNKNOWN
                }
            }
            it("그 밖의 오류와 타임아웃은 결과 불명으로 본다") {
                listOf(
                    "NOT_FOUND_PAYMENT" to 404,
                    "NOT_FOUND_PAYMENT_SESSION" to 409,
                    "REJECT_CARD_PAYMENT" to 409,
                    "UNKNOWN_ERROR" to 409,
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

        it("승인과 조회 모두 금액·잔액·결제 식별자가 맞아야 승인으로 처리한다") {
            val done = payment("DONE")
            val inconsistent = listOf(
                done.copy(totalAmount = 1_200, balanceAmount = 1_200),
                done.copy(balanceAmount = 700),
                done.copy(status = "CANCELED", balanceAmount = 0),
                done.copy(paymentKey = "other-key"),
                done.copy(orderId = "other-attempt"),
                done.copy(status = "IN_PROGRESS", totalAmount = 500),
                done.copy(status = "EXPIRED", totalAmount = 500),
            )
            inconsistent.forEach { observed ->
                every { tossPaymentsClient.confirm("pk", "a1", 1_000, "a1") } returns observed
                every { tossPaymentsClient.getByPaymentKey("pk") } returns observed

                confirm() shouldBe PaymentOutcome.UNKNOWN
                lookup() shouldBe PaymentOutcome.UNKNOWN
            }
        }

        it("마지막 취소 거래의 결제 식별자와 금액·잔액·사유·상태가 맞아야 환불을 확정한다") {
            val cancel = PaymentLookupResponse.Cancel("tx", 300, "반품", "DONE", 700)
            val receipt = payment("PARTIAL_CANCELED").copy(
                balanceAmount = 700,
                lastTransactionKey = "tx",
                cancels = listOf(cancel),
            )
            val inconsistent = listOf(
                receipt.copy(paymentKey = "another"),
                receipt.copy(orderId = "another"),
                receipt.copy(lastTransactionKey = "other-transaction"),
                receipt.copy(status = "DONE"),
                receipt.copy(balanceAmount = 0),
                receipt.copy(cancels = null),
                receipt.copy(cancels = listOf(cancel.copy(cancelAmount = 500))),
                receipt.copy(cancels = listOf(cancel.copy(cancelReason = "다른 사유"))),
                receipt.copy(cancels = listOf(cancel.copy(cancelStatus = "IN_PROGRESS"))),
                receipt.copy(cancels = listOf(cancel.copy(refundableAmount = 500))),
            )
            (listOf(receipt) + inconsistent).forEach { observed ->
                every { tossPaymentsClient.cancel("pk", "반품", 300, "idem") } returns observed
                tossPaymentAdapter.cancel("a1", "pk", "반품", 300, "idem") shouldBe (observed == receipt)
            }
        }

        it("승인과 완료된 전체·부분 취소만 거래로 분류하고 나머지는 상세 대사에 넘긴다") {
            val from = Instant.EPOCH
            val to = from.plusSeconds(100)
            val states = listOf("DONE", "CANCELED", "PARTIAL_CANCELED", "EXPIRED", "WAITING_FOR_DEPOSIT", "NEW")
            every { tossPaymentsClient.transactions(from, to) } returns states.map { status ->
                TransactionResponse("tx", "pk", "a1", status, 1_000, from)
            }
            tossPaymentAdapter.transactions(from, to).map { it.kind } shouldBe listOf(
                PgTransaction.Kind.APPROVE,
                PgTransaction.Kind.CANCEL,
                PgTransaction.Kind.CANCEL,
                PgTransaction.Kind.OTHER,
                PgTransaction.Kind.OTHER,
                PgTransaction.Kind.OTHER,
            )
        }

        describe("조회 상태") {
            it("정상 승인과 최종 거절을 구분하고 취소 이력이 있는 응답은 보류한다") {
                mapOf(
                    "DONE" to PaymentOutcome.APPROVED,
                    "PARTIAL_CANCELED" to PaymentOutcome.UNKNOWN,
                    "CANCELED" to PaymentOutcome.UNKNOWN,
                    "ABORTED" to PaymentOutcome.DECLINED,
                    "EXPIRED" to PaymentOutcome.DECLINED,
                    "IN_PROGRESS" to null,
                    "READY" to null,
                ).forEach { (status, expected) ->
                    every { tossPaymentsClient.getByPaymentKey("pk") } returns payment(status)
                    lookup() shouldBe expected
                }
                every { tossPaymentsClient.getByPaymentKey("pk") } returns null
                lookup() shouldBe null
            }
        }
    })
