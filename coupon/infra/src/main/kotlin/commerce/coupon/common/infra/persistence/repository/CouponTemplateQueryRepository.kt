package commerce.coupon.common.infra.persistence.repository

import com.querydsl.jpa.JPAExpressions
import com.querydsl.jpa.impl.JPAQueryFactory
import commerce.coupon.common.infra.persistence.entity.QCouponTemplateEntity
import commerce.coupon.common.infra.persistence.entity.QCouponTemplateStatsEntity
import jakarta.persistence.EntityManager
import org.springframework.stereotype.Repository

@Repository
class CouponTemplateQueryRepository(
    private val jpaQueryFactory: JPAQueryFactory,
    private val entityManager: EntityManager,
) {
    fun incrementIssueCountWithinLimit(templateId: Long): Boolean {
        val stats = QCouponTemplateStatsEntity.couponTemplateStatsEntity
        val template = QCouponTemplateEntity.couponTemplateEntity
        val maxIssueCount =
            JPAExpressions
                .select(template.maxIssueCount)
                .from(template)
                .where(template.id.eq(templateId))
        entityManager.flush()
        val updated =
            jpaQueryFactory
                .update(stats)
                .set(stats.issueCount, stats.issueCount.add(1))
                .where(stats.templateId.eq(templateId), stats.issueCount.lt(maxIssueCount))
                .execute()
        entityManager.clear()
        return updated == 1L
    }
}
