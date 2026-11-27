package commerce.coupon.common.application.port

import commerce.coupon.common.application.dto.CouponOwner
import commerce.coupon.common.application.dto.ReservableCoupon
import commerce.coupon.common.application.dto.UserCouponView
import commerce.coupon.common.domain.UserCouponStatus
import java.time.Instant

interface UserCouponRepository {
    fun findIdByIssueKey(issueKey: String): Long?
    fun insert(userId: Long, templateId: Long, expiresAt: Instant, source: String, issueKey: String?, sourceUsageId: String?, now: Instant): Long
    fun findReservable(userCouponId: Long): ReservableCoupon?
    /** ISSUED이고 만료 전일 때만 이 시도가 쥡니다. 경쟁하면 한쪽만 true. */
    fun tryReserve(userCouponId: Long, userId: Long, attemptId: String, now: Instant): Boolean
    fun status(userCouponId: Long): Pair<UserCouponStatus, String?>
    /** 이 시도가 from 상태로 쥐고 있을 때만 to로. */
    fun move(userCouponId: Long, attemptId: String, from: UserCouponStatus, to: UserCouponStatus): Boolean
    fun lockOwner(userCouponId: Long): CouponOwner
    fun listByUser(userId: Long): List<UserCouponView>
}
