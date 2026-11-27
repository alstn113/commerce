package com.daon.commerce.coupon.common.infra.persistence

import com.daon.commerce.coupon.common.application.dto.FirstComeEvent
import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.coupon.common.domain.CouponTemplate
import com.daon.commerce.coupon.common.domain.DiscountPolicy
import com.daon.commerce.coupon.common.domain.firstComeEndOf
import com.daon.commerce.coupon.common.infra.persistence.entity.CouponTemplateEntity
import com.daon.commerce.coupon.common.infra.persistence.entity.CouponTemplateStatsEntity
import com.daon.commerce.coupon.common.infra.persistence.repository.CouponTemplateJpaRepository
import com.daon.commerce.coupon.common.infra.persistence.repository.CouponTemplateQueryRepository
import com.daon.commerce.coupon.common.infra.persistence.repository.CouponTemplateStatsJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class TemplatePersistenceAdapter(
    private val couponTemplateJpaRepository: CouponTemplateJpaRepository,
    private val couponTemplateStatsJpaRepository: CouponTemplateStatsJpaRepository,
    private val couponTemplateQueryRepository: CouponTemplateQueryRepository,
    private val entityManager: EntityManager,
) : TemplateRepository {
    override fun create(
        name: String,
        discountPolicy: DiscountPolicy,
        maxIssueCount: Int,
        validDays: Int,
        firstCome: Boolean,
        createdAt: Instant,
        waitingRoom: Boolean,
    ): Long {
        val template =
            CouponTemplateEntity.of(
                name = name,
                discountPolicy = discountPolicy,
                maxIssueCount = maxIssueCount,
                validDays = validDays,
                firstCome = firstCome,
                createdAt = createdAt,
                waitingRoom = waitingRoom,
            )
        entityManager.persist(template)
        val templateId = checkNotNull(template.id) { "template id not generated" }
        entityManager.persist(CouponTemplateStatsEntity(templateId = templateId, issueCount = 0))
        return templateId
    }

    override fun findIssueCount(templateId: Long): Int? {
        return couponTemplateStatsJpaRepository.findIssueCount(templateId)
    }

    override fun lockIssueCount(templateId: Long): Int? {
        return couponTemplateStatsJpaRepository.findForUpdate(templateId)?.issueCount
    }

    override fun find(templateId: Long): CouponTemplate {
        val template = checkNotNull(couponTemplateJpaRepository.findByIdOrNull(templateId)) { "template $templateId" }
        return template.toDomain()
    }

    override fun openFirstComeEvents(now: Instant): List<FirstComeEvent> {
        return couponTemplateJpaRepository.findOpenFirstComeEvents(now).map { template ->
            val createdAt = checkNotNull(template.createdAt) { "template ${template.id} has no created_at" }
            FirstComeEvent(
                templateId = checkNotNull(template.id),
                maxIssueCount = template.maxIssueCount,
                until = firstComeEndOf(createdAt = createdAt, validDays = template.validDays),
                waitingRoom = template.waitingRoom,
            )
        }
    }

    override fun incrementIssueCount(templateId: Long): Boolean {
        return couponTemplateQueryRepository.incrementIssueCount(templateId)
    }
}
