package com.commerce.coupon.common.infra.persistence

import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.common.domain.CouponTemplate
import com.commerce.coupon.common.domain.DiscountPolicy
import com.commerce.coupon.common.infra.persistence.entity.CouponIssuanceCounterEntity
import com.commerce.coupon.common.infra.persistence.entity.CouponTemplateEntity
import com.commerce.coupon.common.infra.persistence.repository.CouponIssuanceCounterJpaRepository
import com.commerce.coupon.common.infra.persistence.repository.CouponTemplateJpaRepository
import com.commerce.coupon.common.infra.persistence.repository.CouponTemplateQueryRepository
import jakarta.persistence.EntityManager
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Repository
@Transactional
class TemplatePersistenceAdapter(
    private val couponTemplateJpaRepository: CouponTemplateJpaRepository,
    private val couponIssuanceCounterJpaRepository: CouponIssuanceCounterJpaRepository,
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
    ): Long {
        val template =
            CouponTemplateEntity.of(
                name = name,
                discountPolicy = discountPolicy,
                maxIssueCount = maxIssueCount,
                validDays = validDays,
                firstCome = firstCome,
                createdAt = createdAt,
            )
        entityManager.persist(template)
        val templateId = checkNotNull(template.id) { "template id not generated" }
        entityManager.persist(CouponIssuanceCounterEntity(templateId = templateId, issuedCount = 0))
        return templateId
    }

    override fun findIssuedCount(templateId: Long): Int? {
        return couponIssuanceCounterJpaRepository.findIssuedCount(templateId)
    }

    override fun lockIssuedCount(templateId: Long): Int? {
        return couponIssuanceCounterJpaRepository.findForUpdate(templateId)?.issuedCount
    }

    override fun find(templateId: Long): CouponTemplate {
        val template = checkNotNull(couponTemplateJpaRepository.findByIdOrNull(templateId)) { "template $templateId" }
        return template.toDomain()
    }

    override fun incrementIssuedCount(templateId: Long): Boolean {
        return couponTemplateQueryRepository.incrementIssuedCount(templateId)
    }
}
