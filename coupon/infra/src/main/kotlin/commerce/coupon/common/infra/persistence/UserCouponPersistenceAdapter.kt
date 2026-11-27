package commerce.coupon.common.infra.persistence

import commerce.coupon.common.application.dto.CouponOwner
import commerce.coupon.common.application.dto.ReservableCoupon
import commerce.coupon.common.application.dto.StoredUserCouponResult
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
    private val userCouponJpaRepository: UserCouponJpaRepository,
    private val userCouponQueryRepository: UserCouponQueryRepository,
) : UserCouponRepository {
    override fun findIdByIssueKey(issueKey: String): Long? {
        return userCouponJpaRepository.findIdByIssueKey(issueKey)
    }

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
            userCouponJpaRepository.saveAndFlush(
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

    override fun findReservable(userCouponId: Long): ReservableCoupon? {
        return userCouponQueryRepository.findReservable(userCouponId)
    }

    override fun tryReserveIfIssuedAndUnexpired(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean {
        return userCouponQueryRepository.reserveIfIssued(
            userCouponId = userCouponId,
            userId = userId,
            attemptId = attemptId,
            now = now,
        )
    }

    override fun status(userCouponId: Long): Pair<UserCouponStatus, String?> {
        return userCouponQueryRepository.status(userCouponId)
    }

    override fun moveIfHeldBy(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean {
        return userCouponQueryRepository.move(
            userCouponId = userCouponId,
            attemptId = attemptId,
            from = from,
            to = to,
        )
    }

    override fun lockOwner(userCouponId: Long): CouponOwner {
        val coupon = checkNotNull(userCouponJpaRepository.findForUpdate(userCouponId)) { "user coupon $userCouponId" }
        return coupon.toOwner()
    }

    override fun listByUser(userId: Long): List<StoredUserCouponResult> {
        return userCouponJpaRepository.findAllByUserIdOrderById(userId).map { coupon -> coupon.toResult() }
    }
}
