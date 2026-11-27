package commerce.coupon.common.domain

import java.time.Instant

enum class UserCouponStatus { ISSUED, RESERVED, USED }

/** EXPIRED는 저장하지 않고 읽을 때 판정합니다(만료 배치 없이도 상태가 틀리지 않게). */
fun displayStatus(status: UserCouponStatus, expiresAt: Instant, now: Instant): String =
    if (status == UserCouponStatus.ISSUED && !expiresAt.isAfter(now)) "EXPIRED" else status.name
