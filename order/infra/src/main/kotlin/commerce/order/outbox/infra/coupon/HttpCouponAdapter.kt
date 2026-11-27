package commerce.order.outbox.infra.coupon

import commerce.order.outbox.application.port.CouponPort
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.ReserveResult
import commerce.order.outbox.infra.coupon.dto.CouponResponse
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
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
                body = mapOf(
                    "orderId" to orderId,
                    "paymentAttemptId" to attemptId,
                    "userId" to userId,
                    "finalOrderAmount" to finalOrderAmount,
                ),
            )
        } catch (exception: CallNotPermittedException) {
            return ReserveResult.NotSent
        } catch (exception: CouponUnavailableException) {
            return ReserveResult.Unknown
        }
        if (response.isOk) {
            return ReserveResult.Reserved(
                usageId = response.body["usageId"] as String,
                discountAmount = (response.body["discountAmount"] as Number).toLong(),
            )
        }
        if (response.status >= SERVER_ERROR) {
            return ReserveResult.Unknown
        }
        return ReserveResult.Refused(
            status = response.status,
            reason = response.body["code"].toString(),
        )
    }

    override fun send(
        usageId: String,
        command: CouponCommand,
    ): CouponReply {
        val response = try {
            post(
                path = "/internal/usages/$usageId/${command.name}",
                body = bodyOf(command),
            )
        } catch (exception: CallNotPermittedException) {
            return CouponReply.NotSent("circuit open")
        } catch (exception: CouponUnavailableException) {
            return CouponReply.RetryLater("unavailable")
        }
        return replyOf(response)
    }

    private fun post(
        path: String,
        body: Map<String, Any?>,
    ): CouponResponse {
        return circuitBreaker.executeSupplier { couponHttp.post(path, body) }
    }

    private fun replyOf(response: CouponResponse): CouponReply {
        if (response.isOk) {
            return CouponReply.Done(
                result = response.body["result"] as String?,
                compensationCouponId = (response.body["compensationCouponId"] as Number?)?.toLong(),
                expiresAt = response.body["expiresAt"] as String?,
            )
        }
        if (response.status in RETRYABLE || response.status >= SERVER_ERROR) {
            return CouponReply.RetryLater("${response.status} ${response.body["code"]}")
        }
        return CouponReply.Rejected(
            kind = kindOf(response.status),
            reason = response.body["code"].toString(),
            detail = "${response.status} ${response.body}",
        )
    }

    private fun kindOf(status: Int): RejectKind {
        return when (status) {
            NOT_FOUND -> RejectKind.NOT_FOUND
            CONFLICT -> RejectKind.CONFLICT
            UNPROCESSABLE -> RejectKind.UNPROCESSABLE
            else -> RejectKind.BAD_REQUEST
        }
    }

    private fun bodyOf(command: CouponCommand): Map<String, Any?> {
        return when (command) {
            is CouponCommand.Confirm -> mapOf(
                "discountAmount" to command.discountAmount,
                "seq" to command.sequence,
            )

            is CouponCommand.Release -> mapOf(
                "reason" to command.reason.name,
                "seq" to command.sequence,
            )

            is CouponCommand.Restore -> mapOf(
                "cancelCompletedAt" to command.cancelCompletedAt.toString(),
                "fault" to command.fault.name,
                "seq" to command.sequence,
            )
        }
    }

    companion object {
        const val CIRCUIT_BREAKER = "coupon"
        const val NOT_FOUND = 404
        const val CONFLICT = 409
        const val UNPROCESSABLE = 422
        const val TOO_EARLY = 425
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERROR = 500
        val RETRYABLE = setOf(TOO_EARLY, TOO_MANY_REQUESTS)
    }
}
