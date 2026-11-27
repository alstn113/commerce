package commerce.order.outbox.domain

import commerce.order.cancel.domain.CancelFault
import java.time.Instant

sealed class CouponCommand(
    val name: String,
    val sequence: Int,
) {
    data class Confirm(val discountAmount: Long) : CouponCommand("confirm", 2)

    data class Release(val reason: ReleaseReason) : CouponCommand("release", 3)

    data class Restore(
        val cancelCompletedAt: Instant,
        val fault: CancelFault,
    ) : CouponCommand("restore", 3)
}
