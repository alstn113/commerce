package commerce.order.outbox.infra

import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.outbox.domain.ReserveResult
import commerce.order.outbox.infra.coupon.CouponHttp
import commerce.order.outbox.infra.coupon.CouponUnavailableException
import commerce.order.outbox.infra.coupon.HttpCouponAdapter
import commerce.order.outbox.infra.coupon.dto.CouponResponse
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class HttpCouponAdapterTest :
    DescribeSpec({
        val couponHttp = mockk<CouponHttp>()
        val httpCouponAdapter = HttpCouponAdapter(
            couponHttp = couponHttp,
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
        )

        fun respond(
            status: Int,
            body: Map<String, Any?>,
        ) {
            every { couponHttp.post(any(), any()) } returns CouponResponse(
                status = status,
                body = body,
            )
        }

        fun reserve(): ReserveResult {
            return httpCouponAdapter.reserve(
                userCouponId = 1,
                orderId = 1,
                attemptId = "a",
                userId = 1,
                finalOrderAmount = 20_000,
            )
        }

        describe("send") {
            it("명령 이름과 순번을 쿠폰 서비스 본문 모양으로 보낸다") {
                respond(status = 200, body = mapOf("result" to "RELEASED"))
                val reply = httpCouponAdapter.send(
                    usageId = "a_1",
                    command = CouponCommand.Release(ReleaseReason.PAYMENT_FAILED),
                )
                reply shouldBe CouponReply.Done(
                    result = "RELEASED",
                    compensationCouponId = null,
                    expiresAt = null,
                )
                verify {
                    couponHttp.post(
                        path = "/internal/usages/a_1/release",
                        body = mapOf("reason" to "PAYMENT_FAILED", "seq" to 3),
                    )
                }
            }
            it("425·429·5xx·응답 없음은 나중에 다시로 본다") {
                listOf(425, 429, 500, 503).forEach { status ->
                    respond(status = status, body = mapOf("code" to "X"))
                    httpCouponAdapter.send(usageId = "a_1", command = CouponCommand.Confirm(1))
                        .shouldBeInstanceOf<CouponReply.RetryLater>()
                }
                every { couponHttp.post(any(), any()) } throws CouponUnavailableException()
                httpCouponAdapter.send(usageId = "a_1", command = CouponCommand.Confirm(1))
                    .shouldBeInstanceOf<CouponReply.RetryLater>()
            }
            it("그 밖의 4xx는 계약상 거절 종류와 결과 코드를 담아 영구 거절로 본다") {
                listOf(
                    422 to ("AMOUNT_MISMATCH" to RejectKind.UNPROCESSABLE),
                    422 to ("IDEMPOTENCY_MISMATCH" to RejectKind.UNPROCESSABLE),
                    409 to ("NO_RESERVATION" to RejectKind.CONFLICT),
                    404 to ("USAGE_NOT_FOUND" to RejectKind.NOT_FOUND),
                    400 to ("BAD_SEQ" to RejectKind.BAD_REQUEST),
                ).forEach { (status, expected) ->
                    respond(status = status, body = mapOf("code" to expected.first))
                    val rejected = httpCouponAdapter.send(
                        usageId = "a_1",
                        command = CouponCommand.Confirm(1),
                    ) as CouponReply.Rejected
                    rejected.kind shouldBe expected.second
                    rejected.reason shouldBe expected.first
                }
            }
        }

        describe("reserve") {
            it("200은 예약, 4xx는 거절, 5xx·응답 없음은 모름으로 본다") {
                respond(status = 200, body = mapOf("usageId" to "a_1", "discountAmount" to 3000))
                reserve() shouldBe ReserveResult.Reserved(usageId = "a_1", discountAmount = 3000)
                respond(status = 409, body = mapOf("code" to "COUPON_HELD"))
                reserve() shouldBe ReserveResult.Refused(status = 409, reason = "COUPON_HELD")
                respond(status = 503, body = emptyMap())
                reserve() shouldBe ReserveResult.Unknown
                every { couponHttp.post(any(), any()) } throws CouponUnavailableException()
                reserve() shouldBe ReserveResult.Unknown
            }
        }
    })
