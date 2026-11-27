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
    private val templates: CouponTemplateJpaRepository,
    private val stats: CouponTemplateStatsJpaRepository,
    private val queries: CouponTemplateQueryRepository,
    private val entityManager: EntityManager,
) : TemplateRepository {
    override fun create(
        name: String,
        policy: DiscountPolicy,
        maxIssueCount: Int,
        validDays: Int,
        firstCome: Boolean,
        createdAt: Instant,
        waitingRoom: Boolean,
    ): Long {
        val template =
            CouponTemplateEntity.of(
                name = name,
                policy = policy,
                maxIssueCount = maxIssueCount,
                validDays = validDays,
                firstCome = firstCome,
                createdAt = createdAt,
                waitingRoom = waitingRoom,
            )
        entityManager.persist(template)
        val id = checkNotNull(template.id) { "template id not generated" }
        entityManager.persist(CouponTemplateStatsEntity(templateId = id, issueCount = 0))
        entityManager.flush()
        return id
    }

    override fun issueCount(templateId: Long): Int? = stats.findIssueCount(templateId)

    override fun lockIssueCount(templateId: Long): Int? = stats.findForUpdate(templateId)?.issueCount

    override fun find(templateId: Long): CouponTemplate {
        val template = checkNotNull(templates.findByIdOrNull(templateId)) { "template $templateId" }
        return template.toDomain()
    }

    override fun openFirstComeEvents(now: Instant): List<FirstComeEvent> =
        templates.findOpenFirstComeEvents(now).map { template ->
            val createdAt = checkNotNull(template.createdAt) { "template ${template.id} has no created_at" }
            FirstComeEvent(
                templateId = checkNotNull(template.id),
                maxIssueCount = template.maxIssueCount,
                until = createdAt.plus(Duration.ofDays(template.validDays + 1L)),
                waitingRoom = template.waitingRoom,
            )
        }

    override fun tryIncrementIssueCount(templateId: Long): Boolean = queries.incrementIssueCountWithinLimit(templateId)

    override fun incrementIssueCount(templateId: Long) {
        stats.increment(templateId)
    }
}
