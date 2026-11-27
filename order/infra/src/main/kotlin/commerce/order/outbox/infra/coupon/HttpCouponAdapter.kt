package commerce.order.outbox.infra.coupon

import commerce.order.outbox.application.port.CouponPort
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.CouponReply
import commerce.order.outbox.domain.RejectKind
import commerce.order.outbox.domain.ReserveResult
import org.springframework.stereotype.Component

/** 쿠폰 서비스 HTTP 응답을 사가의 말로 바꿉니다. 상태 코드(425·422·5xx)를 아는 곳은 여기뿐입니다. */
@Component
class HttpCouponAdapter(private val http: CouponHttp) : CouponPort {

    override fun reserve(userCouponId: Long, orderId: Long, attemptId: String, userId: Long, finalOrderAmount: Long): ReserveResult {
        val res = try {
            http.post("/internal/coupons/$userCouponId/reserve",
                mapOf("orderId" to orderId, "paymentAttemptId" to attemptId, "userId" to userId, "finalOrderAmount" to finalOrderAmount))
        } catch (e: CouponUnavailableException) {
            return ReserveResult.Unknown
        }
        return when {
            res.ok -> ReserveResult.Reserved(res.body["usageId"] as String, (res.body["discountAmount"] as Number).toLong())
            res.status >= 500 -> ReserveResult.Unknown
            else -> ReserveResult.Refused(res.status, res.body["code"].toString())
        }
    }

    override fun send(usageId: String, command: CouponCommand): CouponReply {
        val res = try {
            http.post("/internal/usages/$usageId/${command.name}", bodyOf(command))
        } catch (e: CouponUnavailableException) {
            return CouponReply.RetryLater("unavailable")
        }
        return when {
            res.ok -> CouponReply.Done(res.body["result"] as String?, (res.body["compensationCouponId"] as Number?)?.toLong(), res.body["expiresAt"] as String?)
            // 425: 확정 결과가 아직 없음(51 §3-4). 5xx: 일시 장애.
            res.status == 425 || res.status >= 500 -> CouponReply.RetryLater("${res.status} ${res.body["code"]}")
            else -> CouponReply.Rejected(kindOf(res.status), res.body["code"].toString(), "${res.status} ${res.body}")
        }
    }

    private fun kindOf(status: Int) = when (status) {
        404 -> RejectKind.NOT_FOUND
        409 -> RejectKind.CONFLICT
        422 -> RejectKind.UNPROCESSABLE
        else -> RejectKind.BAD_REQUEST
    }

    private fun bodyOf(c: CouponCommand): Map<String, Any?> = when (c) {
        is CouponCommand.Confirm -> mapOf("discountAmount" to c.discountAmount, "seq" to c.seq)
        is CouponCommand.Release -> mapOf("reason" to c.reason.name, "seq" to c.seq)
        is CouponCommand.Restore -> mapOf("cancelCompletedAt" to c.cancelCompletedAt.toString(), "fault" to c.fault.name, "seq" to c.seq)
    }
}
