package commerce.coupon.common.infra.persistence

import commerce.coupon.common.application.dto.FirstComeEvent
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.common.domain.CouponTemplate
import commerce.coupon.common.domain.DiscountPolicy
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JdbcTemplateRepository(private val db: JdbcClient) : TemplateRepository {
    override fun create(name: String, policy: DiscountPolicy, maxIssueCount: Int, validDays: Int, firstCome: Boolean, createdAt: Instant, waitingRoom: Boolean): Long {
        db.sql(
            """INSERT INTO coupon_templates(name, discount_type, discount_value, max_discount, min_order_amount, max_issue_count, valid_days, first_come, created_at, waiting_room)
               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        ).params(listOf(name, policy.type, policy.value, policy.maxDiscount, policy.minOrderAmount, maxIssueCount, validDays, firstCome, createdAt.ts(), waitingRoom)).update()
        val id = db.lastId()
        db.sql("INSERT INTO coupon_template_stats(template_id, issue_count) VALUES (?, 0)").param(id).update()
        return id
    }

    override fun issueCount(templateId: Long): Int? =
        db.sql("SELECT issue_count FROM coupon_template_stats WHERE template_id = ?").param(templateId).query(Int::class.java).optional().orElse(null)

    override fun lockIssueCount(templateId: Long): Int? =
        db.sql("SELECT issue_count FROM coupon_template_stats WHERE template_id = ? FOR UPDATE")
            .param(templateId).query(Int::class.java).optional().orElse(null)

    override fun find(templateId: Long): CouponTemplate =
        db.sql("SELECT discount_type, discount_value, max_discount, min_order_amount, max_issue_count, valid_days, first_come FROM coupon_templates WHERE id = ?")
            .param(templateId).query { rs, _ ->
                CouponTemplate(templateId, DiscountPolicy(rs.getString(1), rs.getLong(2), rs.getObject(3)?.let { (it as Number).toLong() }, rs.getLong(4)),
                    rs.getInt(5), rs.getInt(6), rs.getBoolean(7))
            }.single()

    override fun openFirstComeEvents(now: Instant): List<FirstComeEvent> = db.sql(
        """SELECT id, max_issue_count, created_at, valid_days, waiting_room FROM coupon_templates
           WHERE first_come AND created_at IS NOT NULL AND DATE_ADD(created_at, INTERVAL valid_days + 1 DAY) > ?""",
    ).param(now.ts()).query { rs, _ ->
        FirstComeEvent(rs.getLong(1), rs.getInt(2), rs.getTimestamp(3).toInstant().plus(java.time.Duration.ofDays(rs.getInt(4) + 1L)), rs.getBoolean(5))
    }.list()

    override fun tryIncrementIssueCount(templateId: Long) = db.sql(
        """UPDATE coupon_template_stats s JOIN coupon_templates t ON t.id = s.template_id
           SET s.issue_count = s.issue_count + 1 WHERE s.template_id = ? AND s.issue_count < t.max_issue_count""",
    ).param(templateId).update() == 1

    override fun incrementIssueCount(templateId: Long) {
        db.sql("UPDATE coupon_template_stats SET issue_count = issue_count + 1 WHERE template_id = ?").param(templateId).update()
    }
}
