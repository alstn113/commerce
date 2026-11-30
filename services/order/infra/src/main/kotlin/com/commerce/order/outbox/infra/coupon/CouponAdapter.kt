package com.commerce.order.outbox.infra.coupon

import com.commerce.order.outbox.application.CouponGateway
import com.commerce.order.outbox.domain.ApplicableCoupon
import com.commerce.order.outbox.domain.DiscountCalculation
import com.commerce.order.outbox.domain.ReserveResult
import com.commerce.order.outbox.infra.coupon.config.CouponDiscountProperties
import com.commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import com.commerce.order.outbox.infra.coupon.dto.ReserveCouponRequest
import io.github.resilience4j.bulkhead.BulkheadConfig
import io.github.resilience4j.bulkhead.BulkheadFullException
import io.github.resilience4j.bulkhead.BulkheadRegistry
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class CouponAdapter(
    private val couponClient: CouponClient,
    circuitBreakerRegistry: CircuitBreakerRegistry,
    bulkheadRegistry: BulkheadRegistry,
    couponDiscountProperties: CouponDiscountProperties,
) : CouponGateway {
    private val log = LoggerFactory.getLogger(javaClass)
    private val circuitBreaker = circuitBreakerRegistry.circuitBreaker(CIRCUIT_BREAKER)
    private val discountBulkhead = bulkheadRegistry.bulkhead(
        DISCOUNT_BULKHEAD,
        BulkheadConfig
            .custom()
            .maxConcurrentCalls(couponDiscountProperties.concurrency)
            .maxWaitDuration(Duration.ZERO)
            .writableStackTraceEnabled(false)
            .build(),
    )

    override fun reserve(
        userCouponId: Long,
        orderId: Long,
        attemptId: String,
        userId: Long,
        finalOrderAmount: Long,
    ): ReserveResult {
        val response = try {
            post(
                path = "/internal/v1/coupons/$userCouponId/reserve",
                body = ReserveCouponRequest(
                    orderId = orderId,
                    paymentAttemptId = attemptId,
                    userId = userId,
                    finalOrderAmount = finalOrderAmount,
                ),
            )
        } catch (ignored: CallNotPermittedException) {
            return ReserveResult.NotSent
        } catch (ignored: CouponUnavailableException) {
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

    override fun calculate(userId: Long, orderAmount: Long): DiscountCalculation {
        val response = try {
            discountBulkhead.executeSupplier {
                circuitBreaker.executeSupplier {
                    couponClient.getDiscounts("/internal/v1/coupons/discounts?userId=$userId&orderAmount=$orderAmount")
                }
            }
        } catch (ignored: BulkheadFullException) {
            return DiscountCalculation.Unavailable
        } catch (ignored: CallNotPermittedException) {
            return DiscountCalculation.Unavailable
        } catch (ignored: CouponUnavailableException) {
            return DiscountCalculation.Unavailable
        }
        if (!response.statusCode.is2xxSuccessful) {
            log.warn("coupon discounts rejected: status={}", response.statusCode.value())
            return DiscountCalculation.Unavailable
        }
        return DiscountCalculation.Calculated(
            response.body?.coupons.orEmpty().map { coupon ->
                ApplicableCoupon(
                    userCouponId = coupon.userCouponId,
                    name = coupon.name,
                    discountType = coupon.discountType,
                    discountValue = coupon.discountValue,
                    maxDiscount = coupon.maxDiscount,
                    minOrderAmount = coupon.minOrderAmount,
                    expiresAt = coupon.expiresAt,
                    discountAmount = coupon.discountAmount,
                )
            },
        )
    }

    private fun post(path: String, body: Any): ResponseEntity<CouponUsageResponse> {
        return circuitBreaker.executeSupplier { couponClient.post(path, body) }
    }

    private fun bodyOf(response: ResponseEntity<CouponUsageResponse>): CouponUsageResponse {
        return response.body ?: CouponUsageResponse()
    }

    companion object {
        const val CIRCUIT_BREAKER = "coupon"
        const val DISCOUNT_BULKHEAD = "coupon-discounts"
    }
}
