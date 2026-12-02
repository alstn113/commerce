package com.commerce.coupon.issue.application

import com.commerce.coupon.common.application.UserCouponRepository
import com.commerce.coupon.common.domain.displayStatus
import com.commerce.coupon.issue.application.dto.UserCouponResult
import com.commerce.coupon.issue.application.dto.UserCouponsQuery
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class GetUserCouponsService(private val userCouponRepository: UserCouponRepository, private val clock: Clock) {
    operator fun invoke(query: UserCouponsQuery): List<UserCouponResult> {
        val now = clock.instant()
        return userCouponRepository.listByUser(query.userId).map { owned ->
            val coupon = owned.coupon
            UserCouponResult(
                userCouponId = coupon.id,
                templateId = coupon.templateId,
                status = displayStatus(status = coupon.status, expiresAt = coupon.expiresAt, now = now),
                holderAttemptId = coupon.holderAttemptId,
                expiresAt = coupon.expiresAt,
                source = coupon.source.name,
                name = owned.name,
                discountType = owned.discountPolicy.type,
                discountValue = owned.discountPolicy.value,
                maxDiscount = owned.discountPolicy.maxDiscount,
                minOrderAmount = owned.discountPolicy.minOrderAmount,
            )
        }
    }
}
