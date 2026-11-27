package commerce.coupon.common.application.port

import commerce.coupon.common.application.dto.CouponOwner
import commerce.coupon.common.application.dto.ReservableCoupon
import commerce.coupon.common.application.dto.StoredUserCouponResult
import commerce.coupon.common.domain.UserCouponStatus
import java.time.Instant

interface UserCouponRepository {
    fun findIdByIssueKey(issueKey: String): Long?

    fun insert(
        userId: Long,
        templateId: Long,
        expiresAt: Instant,
        source: String,
        issueKey: String?,
        sourceUsageId: String?,
        now: Instant,
    ): Long

    fun findReservable(userCouponId: Long): ReservableCoupon?

    fun tryReserveIfIssuedAndUnexpired(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean

    fun status(userCouponId: Long): Pair<UserCouponStatus, String?>

    fun moveIfHeldBy(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean

    fun lockOwner(userCouponId: Long): CouponOwner

    fun listByUser(userId: Long): List<StoredUserCouponResult>
}
