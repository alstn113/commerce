package com.commerce.coupon.common.infra.persistence.repository

import com.commerce.coupon.common.infra.persistence.entity.QCouponIssuanceCounterEntity
import com.commerce.coupon.common.infra.persistence.entity.QCouponTemplateEntity
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository

@Repository
class CouponTemplateQueryRepository(private val jpaQueryFactory: JPAQueryFactory) {
    fun incrementIssuedCount(templateId: Long): Boolean {
        val counter = QCouponIssuanceCounterEntity.couponIssuanceCounterEntity
        val template = QCouponTemplateEntity.couponTemplateEntity
        val maxIssueCount =
            JPAExpressions
                .select(template.maxIssueCount)
                .from(template)
                .where(template.id.eq(templateId))
        val updated =
            jpaQueryFactory
                .update(counter)
                .set(counter.issuedCount, counter.issuedCount.add(1))
                .where(counter.templateId.eq(templateId), counter.issuedCount.lt(maxIssueCount))
                .execute()
        return updated == 1L
    }
}
