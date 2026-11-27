package com.daon.commerce.coupon.common.infra.persistence.repository

import com.daon.commerce.coupon.common.application.dto.ReservableCoupon
import com.daon.commerce.coupon.common.domain.DiscountPolicy
import com.daon.commerce.coupon.common.domain.UserCouponStatus
import com.daon.commerce.coupon.common.infra.persistence.entity.QCouponTemplateEntity
import com.daon.commerce.coupon.common.infra.persistence.entity.QUserCouponEntity
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class UserCouponQueryRepository(private val jpaQueryFactory: JPAQueryFactory) {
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

    fun reserve(
        userCouponId: Long,
        userId: Long,
        attemptId: String,
        now: Instant,
    ): Boolean {
        val updated =
            jpaQueryFactory
                .update(coupon)
                .set(coupon.status, UserCouponStatus.RESERVED)
                .set(coupon.holderAttemptId, attemptId)
                .where(
                    coupon.id.eq(userCouponId),
                    coupon.userId.eq(userId),
                    coupon.status.eq(UserCouponStatus.ISSUED),
                    coupon.expiresAt.gt(now),
                ).execute()
        return updated == 1L
    }

    fun move(
        userCouponId: Long,
        attemptId: String,
        from: UserCouponStatus,
        to: UserCouponStatus,
    ): Boolean {
        val update = jpaQueryFactory.update(coupon).set(coupon.status, to)
        if (to == UserCouponStatus.ISSUED) {
            update.setNull(coupon.holderAttemptId)
        } else {
            update.set(coupon.holderAttemptId, attemptId)
        }
        update.where(
            coupon.id.eq(userCouponId),
            coupon.status.eq(from),
            coupon.holderAttemptId.eq(attemptId),
        )
        return update.execute() == 1L
    }
}
