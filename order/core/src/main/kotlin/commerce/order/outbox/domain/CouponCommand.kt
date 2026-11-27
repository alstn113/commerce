package commerce.order.outbox.domain

import commerce.order.cancel.domain.CancelFault
import java.time.Instant

/** 쿠폰 서비스에 보내는 명령(51 §3). seq: confirm 2, release·restore 3. */
sealed class CouponCommand(val name: String, val seq: Int) {
    data class Confirm(val discountAmount: Long) : CouponCommand("confirm", 2)
    data class Release(val reason: ReleaseReason) : CouponCommand("release", 3)
    data class Restore(val cancelCompletedAt: Instant, val fault: CancelFault) : CouponCommand("restore", 3)
}
