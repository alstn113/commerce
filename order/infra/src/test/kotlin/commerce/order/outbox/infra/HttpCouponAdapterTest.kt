package commerce.order.outbox.infra

import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.outbox.domain.ReserveResult
import commerce.order.outbox.infra.coupon.CouponHttp
import commerce.order.outbox.infra.coupon.CouponUnavailableException
import commerce.order.outbox.infra.coupon.HttpCouponAdapter
import commerce.order.outbox.infra.coupon.dto.CouponUsageRequest
import commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.http.ResponseEntity
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule

class HttpCouponAdapterTest :
    DescribeSpec({
        val couponHttp = mockk<CouponHttp>()
        val httpCouponAdapter = HttpCouponAdapter(
            couponHttp = couponHttp,
            circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults(),
        )

        fun respond(
            status: Int,
            body: CouponUsageResponse,
        ) {
            every { couponHttp.post(any(), any()) } returns ResponseEntity.status(status).body(body)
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
                respond(status = 200, body = CouponUsageResponse(result = "RELEASED"))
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
                        body = CouponUsageRequest.Release(
                            reason = ReleaseReason.PAYMENT_FAILED,
                            sequence = 3,
                        ),
                    )
                }
            }
            it("명령 본문은 쿠폰 서비스가 읽는 JSON 모양이다") {
                val jsonMapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()
                val release = CouponUsageRequest.from(CouponCommand.Release(ReleaseReason.PAYMENT_FAILED))
                jsonMapper.writeValueAsString(release) shouldBe """{"reason":"PAYMENT_FAILED","seq":3}"""
                val written = jsonMapper.writeValueAsString(CouponUsageRequest.from(CouponCommand.Confirm(1)))
                written shouldBe """{"discountAmount":1,"seq":2}"""
                jsonMapper.readValue(written, CouponUsageRequest.typeOf("confirm")).toCommand() shouldBe
                    CouponCommand.Confirm(1)
            }
            it("425·429·5xx·응답 없음은 나중에 다시로 본다") {
                listOf(425, 429, 500, 503).forEach { status ->
                    respond(status = status, body = CouponUsageResponse(code = "X"))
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
                    respond(status = status, body = CouponUsageResponse(code = expected.first))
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
                respond(status = 200, body = CouponUsageResponse(usageId = "a_1", discountAmount = 3000))
                reserve() shouldBe ReserveResult.Reserved(usageId = "a_1", discountAmount = 3000)
                respond(status = 409, body = CouponUsageResponse(code = "COUPON_HELD"))
                reserve() shouldBe ReserveResult.Refused(status = 409, reason = "COUPON_HELD")
                respond(status = 503, body = CouponUsageResponse())
                reserve() shouldBe ReserveResult.Unknown
                every { couponHttp.post(any(), any()) } throws CouponUnavailableException()
                reserve() shouldBe ReserveResult.Unknown
            }
        }
    })
