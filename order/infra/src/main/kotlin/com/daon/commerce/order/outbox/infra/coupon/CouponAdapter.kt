package com.daon.commerce.order.outbox.infra.coupon

import com.daon.commerce.order.outbox.application.port.CouponPort
import com.daon.commerce.order.outbox.domain.ReserveResult
import com.daon.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import com.daon.commerce.order.outbox.infra.coupon.dto.ReserveCouponRequest
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component

@Component
class CouponAdapter(
    private val couponClient: CouponClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
) : CouponPort {
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)

    override fun reserve(
        userCouponId: Long,
        orderId: Long,
        attemptId: String,
        userId: Long,
        finalOrderAmount: Long,
    ): ReserveResult {
        val response = try {
            post(
                path = "/internal/coupons/$userCouponId/reserve",
                body = ReserveCouponRequest(
                    orderId = orderId,
                    paymentAttemptId = attemptId,
                    userId = userId,
                    finalOrderAmount = finalOrderAmount,
                ),
            )
        } catch (exception: CallNotPermittedException) {
            return ReserveResult.NotSent
        } catch (exception: CouponUnavailableException) {
            return ReserveResult.Unknown
        }
        val body = bodyOf(response)
        if (response.statusCode.isSameCodeAs(HttpStatus.OK)) {
            return ReserveResult.Reserved(
                usageId = checkNotNull(body.usageId),
                discountAmount = checkNotNull(body.discountAmount),
            )
        }
        if (response.statusCode.is5xxServerError) {
            return ReserveResult.Unknown
        }
        return ReserveResult.Refused(
            status = response.statusCode.value(),
            reason = body.code.toString(),
        )
    }

    private fun post(
        path: String,
        body: Any,
    ): ResponseEntity<CouponUsageResponse> {
        return circuitBreaker.executeSupplier { couponClient.post(path, body) }
    }

    private fun bodyOf(response: ResponseEntity<CouponUsageResponse>): CouponUsageResponse {
        return response.body ?: CouponUsageResponse()
    }

    companion object {
        const val CIRCUIT_BREAKER = "coupon"
    }
}
