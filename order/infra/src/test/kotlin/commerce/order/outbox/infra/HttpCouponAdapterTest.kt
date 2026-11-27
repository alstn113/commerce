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
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

/** 쿠폰 서비스 HTTP 상태 → 사가의 말. 425·422·5xx를 아는 곳이 어댑터뿐입니다. */
class HttpCouponAdapterTest : DescribeSpec({
    val http = mockk<CouponHttp>()
    val adapter = HttpCouponAdapter(http)

    describe("send") {
        it("명령 이름과 순번을 쿠폰 서비스 본문 모양으로 보낸다") {
            every { http.post(any(), any()) } returns CouponResponse(200, mapOf("result" to "RELEASED"))
            adapter.send("a_1", CouponCommand.Release(ReleaseReason.PAYMENT_FAILED)) shouldBe CouponReply.Done("RELEASED", null, null)
            verify { http.post("/internal/usages/a_1/release", mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)) }
        }
        it("425·5xx·응답 없음은 나중에 다시로 본다") {
            listOf(425, 500, 503).forEach {
                every { http.post(any(), any()) } returns CouponResponse(it, mapOf("code" to "X"))
                adapter.send("a_1", CouponCommand.Confirm(1)).shouldBeInstanceOf<CouponReply.RetryLater>()
            }
            every { http.post(any(), any()) } throws CouponUnavailableException()
            adapter.send("a_1", CouponCommand.Confirm(1)).shouldBeInstanceOf<CouponReply.RetryLater>()
        }
        it("그 밖의 4xx는 계약상 거절 종류와 결과 코드를 담아 영구 거절로 본다") {
            listOf(
                422 to ("AMOUNT_MISMATCH" to RejectKind.UNPROCESSABLE), 422 to ("IDEMPOTENCY_MISMATCH" to RejectKind.UNPROCESSABLE),
                409 to ("NO_RESERVATION" to RejectKind.CONFLICT), 404 to ("USAGE_NOT_FOUND" to RejectKind.NOT_FOUND),
                400 to ("BAD_SEQ" to RejectKind.BAD_REQUEST),
            ).forEach { (status, expected) ->
                every { http.post(any(), any()) } returns CouponResponse(status, mapOf("code" to expected.first))
                val r = adapter.send("a_1", CouponCommand.Confirm(1)) as CouponReply.Rejected
                r.kind shouldBe expected.second
                r.reason shouldBe expected.first
            }
        }
    }

    describe("reserve") {
        it("200은 예약, 4xx는 거절, 5xx·응답 없음은 모름으로 본다") {
            every { http.post(any(), any()) } returns CouponResponse(200, mapOf("usageId" to "a_1", "discountAmount" to 3000))
            adapter.reserve(1, 1, "a", 1, 20_000) shouldBe ReserveResult.Reserved("a_1", 3000)
            every { http.post(any(), any()) } returns CouponResponse(409, mapOf("code" to "COUPON_HELD"))
            adapter.reserve(1, 1, "a", 1, 20_000) shouldBe ReserveResult.Refused(409, "COUPON_HELD")
            every { http.post(any(), any()) } returns CouponResponse(503, emptyMap())
            adapter.reserve(1, 1, "a", 1, 20_000) shouldBe ReserveResult.Unknown
            every { http.post(any(), any()) } throws CouponUnavailableException()
            adapter.reserve(1, 1, "a", 1, 20_000) shouldBe ReserveResult.Unknown
        }
    }
})
