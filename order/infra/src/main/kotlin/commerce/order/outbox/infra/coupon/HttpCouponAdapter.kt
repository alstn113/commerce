package commerce.order.outbox.infra.coupon

import commerce.order.outbox.application.port.CouponPort
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.ReserveResult
import commerce.order.outbox.infra.coupon.dto.CouponUsageRequest
import commerce.order.outbox.infra.coupon.dto.CouponUsageResponse
import commerce.order.outbox.infra.coupon.dto.ReserveCouponRequest
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component

@Component
class HttpCouponAdapter(
    private val couponHttp: CouponHttp,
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

    override fun send(
        usageId: String,
        command: CouponCommand,
    ): CouponReply {
        val response = try {
            post(
                path = "/internal/usages/$usageId/${command.name}",
                body = CouponUsageRequest.from(command),
            )
        } catch (exception: CallNotPermittedException) {
            return CouponReply.NotSent("circuit open")
        } catch (exception: CouponUnavailableException) {
            return CouponReply.RetryLater("unavailable")
        }
        val status = response.statusCode
        val body = bodyOf(response)
        if (status.isSameCodeAs(HttpStatus.OK)) {
            return CouponReply.Done(
                result = body.result,
                compensationCouponId = body.compensationCouponId,
                expiresAt = body.expiresAt,
            )
        }
        if (status.value() in RETRYABLE || status.is5xxServerError) {
            return CouponReply.RetryLater("${status.value()} ${body.code}")
        }
        return CouponReply.Rejected(
            kind = kindOf(status),
            reason = body.code.toString(),
            detail = "${status.value()} ${body.code}",
        )
    }

    private fun post(
        path: String,
        body: Any,
    ): ResponseEntity<CouponUsageResponse> {
        return circuitBreaker.executeSupplier { couponHttp.post(path, body) }
    }

    private fun bodyOf(response: ResponseEntity<CouponUsageResponse>): CouponUsageResponse {
        return response.body ?: CouponUsageResponse()
    }

    private fun kindOf(status: HttpStatusCode): RejectKind {
        return when (HttpStatus.resolve(status.value())) {
            HttpStatus.NOT_FOUND -> RejectKind.NOT_FOUND
            HttpStatus.CONFLICT -> RejectKind.CONFLICT
            HttpStatus.UNPROCESSABLE_CONTENT -> RejectKind.UNPROCESSABLE
            else -> RejectKind.BAD_REQUEST
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "coupon"
        val RETRYABLE = setOf(HttpStatus.TOO_EARLY.value(), HttpStatus.TOO_MANY_REQUESTS.value())
    }
}
