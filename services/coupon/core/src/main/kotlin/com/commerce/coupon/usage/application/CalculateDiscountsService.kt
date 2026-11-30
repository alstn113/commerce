package com.commerce.coupon.usage.application

import com.commerce.coupon.common.application.UserCouponRepository
import com.commerce.coupon.usage.application.dto.CalculateDiscountsQuery
import com.commerce.coupon.usage.application.dto.CalculatedDiscountResult
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

@Service
class CalculateDiscountsService(private val userCouponRepository: UserCouponRepository, private val clock: Clock) {
    @Transactional(readOnly = true)
    operator fun invoke(query: CalculateDiscountsQuery): List<CalculatedDiscountResult> {
        return userCouponRepository
            .findUsable(userId = query.userId, now = clock.instant())
            .filter { coupon -> coupon.discountPolicy.meetsMinimum(query.orderAmount) }
            .map { coupon ->
                CalculatedDiscountResult(
                    userCouponId = coupon.userCouponId,
                    templateId = coupon.templateId,
                    name = coupon.name,
                    discountType = coupon.discountPolicy.type,
                    discountValue = coupon.discountPolicy.value,
                    maxDiscount = coupon.discountPolicy.maxDiscount,
                    minOrderAmount = coupon.discountPolicy.minOrderAmount,
                    expiresAt = coupon.expiresAt,
                    discountAmount = coupon.discountPolicy.discountFor(query.orderAmount),
                )
            }.sortedByDescending { result -> result.discountAmount }
    }
}
