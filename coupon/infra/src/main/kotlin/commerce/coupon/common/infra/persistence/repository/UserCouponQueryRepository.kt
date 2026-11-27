package commerce.coupon.common.infra.persistence.repository

import com.querydsl.jpa.impl.JPAQueryFactory
import com.querydsl.jpa.impl.JPAUpdateClause
import commerce.coupon.common.application.dto.ReservableCoupon
import commerce.coupon.common.domain.DiscountPolicy
import commerce.coupon.common.domain.UserCouponStatus
import commerce.coupon.common.infra.persistence.entity.QCouponTemplateEntity
import commerce.coupon.common.infra.persistence.entity.QUserCouponEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserCouponQueryRepository(
    private val jpaQueryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
    private val coupon = QUserCouponEntity.userCouponEntity
    private val template = QCouponTemplateEntity.couponTemplateEntity

    fun findReservable(userCouponId: Long): ReservableCoupon? {
        val tuple =
            jpaQueryFactory
                .select(
                    coupon.userId,
                    coupon.expiresAt,
                    template.discountType,
                    template.discountValue,
                    template.maxDiscount,
                    template.minOrderAmount,
                ).from(coupon)
                .join(template)
                .on(template.id.eq(coupon.templateId))
                .where(coupon.id.eq(userCouponId))
                .fetchOne() ?: return null
        return ReservableCoupon(
            userId = checkNotNull(tuple.get(coupon.userId)),
            expiresAt = checkNotNull(tuple.get(coupon.expiresAt)),
            discountPolicy =
            DiscountPolicy(
                type = checkNotNull(tuple.get(template.discountType)),
                value = checkNotNull(tuple.get(template.discountValue)),
                maxDiscount = tuple.get(template.maxDiscount),
                minOrderAmount = checkNotNull(tuple.get(template.minOrderAmount)),
            ),
        )
    }

    fun status(userCouponId: Long): Pair<UserCouponStatus, String?> {
        val tuple =
            checkNotNull(
                jpaQueryFactory
                    .select(coupon.status, coupon.holderAttemptId)
                    .from(coupon)
                    .where(coupon.id.eq(userCouponId))
                    .fetchOne(),
            ) { "user coupon $userCouponId" }
        return UserCouponStatus.valueOf(checkNotNull(tuple.get(coupon.status))) to tuple.get(coupon.holderAttemptId)
    }

    fun reserveIfIssued(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean {
        val update =
            jpaQueryFactory
                .update(coupon)
                .set(coupon.status, UserCouponStatus.RESERVED.name)
                .set(coupon.holderAttemptId, attemptId)
                .where(
                    coupon.id.eq(userCouponId),
                    coupon.userId.eq(userId),
                    coupon.status.eq(UserCouponStatus.ISSUED.name),
                    coupon.expiresAt.gt(now),
                )
        return execute(update) == 1L
    }

    fun move(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean {
        val update = jpaQueryFactory.update(coupon).set(coupon.status, to.name)
        if (to == UserCouponStatus.ISSUED) {
            update.setNull(coupon.holderAttemptId)
        } else {
            update.set(coupon.holderAttemptId, attemptId)
        }
        update.where(
            coupon.id.eq(userCouponId),
            coupon.status.eq(from.name),
            coupon.holderAttemptId.eq(attemptId),
        )
        return execute(update) == 1L
    }

    private fun execute(update: JPAUpdateClause): Long {
        entityManager.flush()
        val updated = update.execute()
        entityManager.clear()
        return updated
    }
}
