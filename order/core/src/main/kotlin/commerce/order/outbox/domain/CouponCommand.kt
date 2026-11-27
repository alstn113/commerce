package commerce.order.outbox.domain

import commerce.order.common.domain.CancelFault
import java.time.Instant

sealed class CouponCommand(
    val type: CouponCommandType,
    val sequence: Int,
) {
    data class Confirm(val discountAmount: Long) : CouponCommand(CouponCommandType.CONFIRM, 2)

    data class Release(val reason: ReleaseReason) : CouponCommand(CouponCommandType.RELEASE, 3)

    data class Restore(
        val cancelCompletedAt: Instant,
        val fault: CancelFault,
    ) : CouponCommand(CouponCommandType.RESTORE, 3)
}
