package com.daon.commerce.order.outbox.infra

import com.daon.commerce.order.outbox.domain.ReserveResult
import com.daon.commerce.order.outbox.infra.coupon.CouponHttp
import com.daon.commerce.order.outbox.infra.coupon.CouponUnavailableException
import com.daon.commerce.order.outbox.infra.coupon.HttpCouponAdapter
import com.daon.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.http.ResponseEntity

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
