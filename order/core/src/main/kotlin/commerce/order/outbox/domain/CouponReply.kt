package commerce.order.outbox.domain

sealed class CouponReply {
    data class Done(
        val result: String?,
        val compensationCouponId: Long?,
        val expiresAt: String?,
    ) : CouponReply()

    data class RetryLater(val why: String) : CouponReply()

    data class NotSent(val why: String) : CouponReply()

    data class Rejected(
        val kind: RejectKind,
        val reason: String,
        val detail: String,
    ) : CouponReply()
}
