package commerce.coupon.infra.persistence

import commerce.coupon.application.TemplateRepository
import commerce.coupon.domain.CouponTemplate
import commerce.coupon.domain.DiscountPolicy
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

@Repository
class JdbcTemplateRepository(private val db: JdbcClient) : TemplateRepository {
    override fun create(name: String, policy: DiscountPolicy, maxIssueCount: Int, validDays: Int): Long {
        db.sql(
            """INSERT INTO coupon_templates(name, discount_type, discount_value, max_discount, min_order_amount, max_issue_count, valid_days)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(name, policy.type, policy.value, policy.maxDiscount, policy.minOrderAmount, maxIssueCount, validDays).update()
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
        db.sql("SELECT discount_type, discount_value, max_discount, min_order_amount, max_issue_count, valid_days FROM coupon_templates WHERE id = ?")
            .param(templateId).query { rs, _ ->
                CouponTemplate(templateId, DiscountPolicy(rs.getString(1), rs.getLong(2), rs.getObject(3)?.let { (it as Number).toLong() }, rs.getLong(4)),
                    rs.getInt(5), rs.getInt(6))
            }.single()

    override fun incrementIssueCount(templateId: Long) {
        db.sql("UPDATE coupon_template_stats SET issue_count = issue_count + 1 WHERE template_id = ?").param(templateId).update()
    }
}
