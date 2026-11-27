package commerce.coupon.common.infra.persistence

import commerce.coupon.common.application.dto.CouponOwner
import commerce.coupon.common.application.dto.ReservableCoupon
import commerce.coupon.common.application.dto.UserCouponView
import commerce.coupon.common.application.port.UserCouponRepository
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.common.infra.persistence.entity.UserCouponEntity
import commerce.coupon.common.infra.persistence.repository.UserCouponJpaRepository
import commerce.coupon.common.infra.persistence.repository.UserCouponQueryRepository
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class UserCouponPersistenceAdapter(
    private val coupons: UserCouponJpaRepository,
    private val queries: UserCouponQueryRepository,
) : UserCouponRepository {
    override fun findIdByIssueKey(issueKey: String): Long? = coupons.findIdByIssueKey(issueKey)

    override fun insert(
        userId: Long,
        templateId: Long,
        expiresAt: Instant,
        source: String,
        issueKey: String?,
        sourceUsageId: String?,
        now: Instant,
    ): Long {
        val coupon =
            coupons.saveAndFlush(
                UserCouponEntity(
                    userId = userId,
                    templateId = templateId,
                    status = UserCouponStatus.ISSUED.name,
                    holderAttemptId = null,
                    expiresAt = expiresAt,
                    source = source,
                    issueKey = issueKey,
                    sourceUsageId = sourceUsageId,
                    issuedAt = now,
                ),
            )
        return checkNotNull(coupon.id) { "user coupon id not generated" }
    }

    override fun findReservable(userCouponId: Long): ReservableCoupon? = queries.findReservable(userCouponId)

    override fun tryReserve(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean = queries.reserveIfIssued(userCouponId, userId, attemptId, now)

    override fun status(userCouponId: Long): Pair<UserCouponStatus, String?> = queries.status(userCouponId)

    override fun move(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean = queries.move(userCouponId, attemptId, from, to)

    override fun lockOwner(userCouponId: Long): CouponOwner {
        val coupon = checkNotNull(coupons.findForUpdate(userCouponId)) { "user coupon $userCouponId" }
        return coupon.toOwner()
    }

    override fun listByUser(userId: Long): List<UserCouponView> = coupons.findAllByUserIdOrderById(userId).map { it.toView() }
}
