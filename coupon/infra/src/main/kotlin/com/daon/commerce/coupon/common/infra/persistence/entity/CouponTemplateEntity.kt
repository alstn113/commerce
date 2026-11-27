package com.daon.commerce.coupon.common.infra.persistence.entity

import com.daon.commerce.coupon.common.domain.CouponTemplate
import com.daon.commerce.coupon.common.domain.DiscountPolicy
import jakarta.persistence.Entity
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "coupon_templates")
class CouponTemplateEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,
    var name: String,
    var discountType: String,
    var discountValue: Long,
    var maxDiscount: Long?,
    var minOrderAmount: Long,
    var maxIssueCount: Int,
    var validDays: Int,
    var firstCome: Boolean,
    var createdAt: Instant?,
    var waitingRoom: Boolean,
) {
    fun toDomain(): CouponTemplate {
        return CouponTemplate(
            id = checkNotNull(id) { "template not persisted" },
            discountPolicy =
            DiscountPolicy(
                type = discountType,
                value = discountValue,
                maxDiscount = maxDiscount,
                minOrderAmount = minOrderAmount,
            ),
            maxIssueCount = maxIssueCount,
            validDays = validDays,
            firstCome = firstCome,
        )
    }

    companion object {
        fun of(
            name: String,
            discountPolicy: DiscountPolicy,
            maxIssueCount: Int,
            validDays: Int,
            firstCome: Boolean,
            createdAt: Instant,
            waitingRoom: Boolean,
        ): CouponTemplateEntity {
            return CouponTemplateEntity(
                name = name,
                discountType = discountPolicy.type,
                discountValue = discountPolicy.value,
                maxDiscount = discountPolicy.maxDiscount,
                minOrderAmount = discountPolicy.minOrderAmount,
                maxIssueCount = maxIssueCount,
                validDays = validDays,
                firstCome = firstCome,
                createdAt = createdAt,
                waitingRoom = waitingRoom,
            )
        }
    }
}
