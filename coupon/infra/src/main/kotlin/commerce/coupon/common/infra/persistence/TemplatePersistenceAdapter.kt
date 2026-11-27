package commerce.coupon.common.infra.persistence

import commerce.coupon.common.application.dto.FirstComeEvent
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.common.domain.CouponTemplate
import commerce.coupon.common.domain.DiscountPolicy
import commerce.coupon.common.infra.persistence.entity.CouponTemplateEntity
import commerce.coupon.common.infra.persistence.entity.CouponTemplateStatsEntity
import commerce.coupon.common.infra.persistence.repository.CouponTemplateJpaRepository
import commerce.coupon.common.infra.persistence.repository.CouponTemplateQueryRepository
import commerce.coupon.common.infra.persistence.repository.CouponTemplateStatsJpaRepository
import jakarta.persistence.EntityManager
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.time.Duration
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
        entityManager.flush()
        return templateId
    }

    override fun issueCountWithoutLock(templateId: Long): Int? {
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
                until = createdAt.plus(Duration.ofDays(template.validDays + 1L)),
                waitingRoom = template.waitingRoom,
            )
        }
    }

    override fun tryIncrementIssueCountWithinLimit(templateId: Long): Boolean {
        return couponTemplateQueryRepository.incrementIssueCountWithinLimit(templateId)
    }

    override fun incrementIssueCount(templateId: Long) {
        couponTemplateStatsJpaRepository.increment(templateId)
    }
}
