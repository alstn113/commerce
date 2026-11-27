package com.daon.commerce.coupon.common.infra.persistence

import com.daon.commerce.coupon.common.application.dto.ReservableCoupon
import com.daon.commerce.coupon.common.application.port.UserCouponRepository
import com.daon.commerce.coupon.common.domain.CouponSource
import com.daon.commerce.coupon.common.domain.UserCoupon
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.common.infra.persistence.entity.UserCouponEntity
import com.daon.commerce.coupon.common.infra.persistence.repository.UserCouponJpaRepository
import com.daon.commerce.coupon.common.infra.persistence.repository.UserCouponQueryRepository
import org.springframework.data.repository.findByIdOrNull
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
        source: CouponSource,
        issueKey: String?,
        sourceUsageId: String?,
        now: Instant,
    ): Long {
        val coupon =
            userCouponJpaRepository.save(
                UserCouponEntity(
                    userId = userId,
                    templateId = templateId,
                    status = UserCouponStatus.ISSUED,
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

    override fun find(userCouponId: Long): UserCoupon {
        val coupon = checkNotNull(userCouponJpaRepository.findByIdOrNull(userCouponId)) { "user coupon $userCouponId" }
        return coupon.toDomain()
    }

    override fun lock(userCouponId: Long): UserCoupon {
        val coupon = checkNotNull(userCouponJpaRepository.findForUpdate(userCouponId)) { "user coupon $userCouponId" }
        return coupon.toDomain()
    }

    override fun findReservable(userCouponId: Long): ReservableCoupon? {
        return userCouponQueryRepository.findReservable(userCouponId)
    }

    override fun reserve(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean {
        return userCouponQueryRepository.reserve(
            userCouponId = userCouponId,
            userId = userId,
            attemptId = attemptId,
            now = now,
        )
    }

    override fun move(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean {
        return userCouponQueryRepository.move(userCouponId = userCouponId, attemptId = attemptId, from = from, to = to)
    }

    override fun listByUser(userId: Long): List<UserCoupon> {
        return userCouponJpaRepository.findAllByUserIdOrderById(userId).map { coupon -> coupon.toDomain() }
    }
}
