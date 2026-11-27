package com.daon.commerce.coupon.common.infra.persistence.repository

import com.daon.commerce.coupon.common.infra.persistence.entity.QCouponTemplateEntity
import com.daon.commerce.coupon.common.infra.persistence.entity.QCouponTemplateStatsEntity
import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import org.springframework.stereotype.Repository

@Repository
class CouponTemplateQueryRepository(private val jpaQueryFactory: JPAQueryFactory) {
    fun incrementIssueCount(templateId: Long): Boolean {
        val stats = QCouponTemplateStatsEntity.couponTemplateStatsEntity
        val template = QCouponTemplateEntity.couponTemplateEntity
        val maxIssueCount =
            JPAExpressions
                .select(template.maxIssueCount)
                .from(template)
                .where(template.id.eq(templateId))
        val updated =
            jpaQueryFactory
                .update(stats)
                .set(stats.issueCount, stats.issueCount.add(1))
                .where(stats.templateId.eq(templateId), stats.issueCount.lt(maxIssueCount))
                .execute()
        return updated == 1L
    }
}
