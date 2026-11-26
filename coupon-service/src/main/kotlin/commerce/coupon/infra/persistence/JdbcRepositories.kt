package commerce.coupon.infra.persistence

import commerce.coupon.application.CommandLogRepository
import commerce.coupon.application.CommandRecord
import commerce.coupon.application.CouponOwner
import commerce.coupon.application.ReservableCoupon
import commerce.coupon.application.StoredReply
import commerce.coupon.application.TemplateRepository
import commerce.coupon.application.UsageRepository
import commerce.coupon.application.UserCouponRepository
import commerce.coupon.application.UserCouponView
import commerce.coupon.domain.CouponTemplate
import commerce.coupon.domain.CouponUsage
import commerce.coupon.domain.DiscountPolicy
import commerce.coupon.domain.UsageStatus
import commerce.coupon.domain.UserCouponStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

private fun Instant.ts(): Timestamp = Timestamp.from(this)
private fun JdbcClient.lastId() = sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()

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

@Repository
class JdbcUserCouponRepository(private val db: JdbcClient) : UserCouponRepository {
    override fun findIdByIssueKey(issueKey: String): Long? =
        db.sql("SELECT id FROM user_coupons WHERE issue_key = ?").param(issueKey).query(Long::class.java).optional().orElse(null)

    override fun insert(userId: Long, templateId: Long, expiresAt: Instant, source: String, issueKey: String?, sourceUsageId: String?, now: Instant): Long {
        db.sql(
            """INSERT INTO user_coupons(user_id, template_id, status, expires_at, source, issue_key, source_usage_id, issued_at)
               VALUES (?, ?, 'ISSUED', ?, ?, ?, ?, ?)""",
        ).params(userId, templateId, expiresAt.ts(), source, issueKey, sourceUsageId, now.ts()).update()
        return db.lastId()
    }

    override fun findReservable(userCouponId: Long): ReservableCoupon? = db.sql(
        """SELECT c.user_id, c.expires_at, t.discount_type, t.discount_value, t.max_discount, t.min_order_amount
           FROM user_coupons c JOIN coupon_templates t ON t.id = c.template_id WHERE c.id = ?""",
    ).param(userCouponId).query { rs, _ ->
        ReservableCoupon(rs.getLong(1), rs.getTimestamp(2).toInstant(),
            DiscountPolicy(rs.getString(3), rs.getLong(4), rs.getObject(5)?.let { (it as Number).toLong() }, rs.getLong(6)))
    }.optional().orElse(null)

    override fun tryReserve(userCouponId: Long, userId: Long, attemptId: String, now: Instant) = db.sql(
        """UPDATE user_coupons SET status = 'RESERVED', holder_attempt_id = ?
           WHERE id = ? AND user_id = ? AND status = 'ISSUED' AND expires_at > ?""",
    ).params(attemptId, userCouponId, userId, now.ts()).update() == 1

    override fun status(userCouponId: Long): Pair<UserCouponStatus, String?> =
        db.sql("SELECT status, holder_attempt_id FROM user_coupons WHERE id = ?").param(userCouponId)
            .query { rs, _ -> UserCouponStatus.valueOf(rs.getString(1)) to rs.getString(2) }.single()

    override fun move(userCouponId: Long, attemptId: String, from: UserCouponStatus, to: UserCouponStatus): Boolean {
        val holder = if (to == UserCouponStatus.ISSUED) null else attemptId
        return db.sql("UPDATE user_coupons SET status = ?, holder_attempt_id = ? WHERE id = ? AND status = ? AND holder_attempt_id = ?")
            .params(to.name, holder, userCouponId, from.name, attemptId).update() == 1
    }

    override fun lockOwner(userCouponId: Long): CouponOwner =
        db.sql("SELECT user_id, template_id, expires_at FROM user_coupons WHERE id = ? FOR UPDATE").param(userCouponId)
            .query { rs, _ -> CouponOwner(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).toInstant()) }.single()

    override fun listByUser(userId: Long): List<UserCouponView> =
        db.sql("SELECT id, template_id, status, holder_attempt_id, expires_at, source FROM user_coupons WHERE user_id = ? ORDER BY id")
            .param(userId).query { rs, _ ->
                UserCouponView(rs.getLong(1), rs.getLong(2), UserCouponStatus.valueOf(rs.getString(3)), rs.getString(4),
                    rs.getTimestamp(5).toInstant(), rs.getString(6))
            }.list()
}

@Repository
class JdbcUsageRepository(private val db: JdbcClient) : UsageRepository {
    private val columns = "usage_id, payment_attempt_id, user_coupon_id, status, discount_amount"
    private fun map(rs: java.sql.ResultSet) =
        CouponUsage(rs.getString(1), rs.getString(2), rs.getLong(3), UsageStatus.valueOf(rs.getString(4)), rs.getObject(5)?.let { (it as Number).toLong() })

    override fun lock(usageId: String): CouponUsage? =
        db.sql("SELECT $columns FROM coupon_usages WHERE usage_id = ? FOR UPDATE").param(usageId).query { rs, _ -> map(rs) }.optional().orElse(null)

    override fun insert(usageId: String, orderId: Long?, attemptId: String, userCouponId: Long, status: UsageStatus, discount: Long?, now: Instant) {
        db.sql(
            """INSERT INTO coupon_usages(usage_id, order_id, payment_attempt_id, user_coupon_id, status, discount_amount, updated_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(usageId, orderId, attemptId, userCouponId, status.name, discount, now.ts()).update()
    }

    override fun setStatus(usageId: String, status: UsageStatus, now: Instant) {
        db.sql("UPDATE coupon_usages SET status = ?, updated_at = ? WHERE usage_id = ?").params(status.name, now.ts(), usageId).update()
    }

    override fun findByUsageOrAttempt(usageId: String?, attemptId: String?): List<CouponUsage> =
        db.sql("SELECT $columns FROM coupon_usages WHERE usage_id = ? OR payment_attempt_id = ?").params(usageId, attemptId)
            .query { rs, _ -> map(rs) }.list()
}

@Repository
class JdbcCommandLogRepository(private val db: JdbcClient, private val json: com.fasterxml.jackson.databind.ObjectMapper) : CommandLogRepository {
    @Suppress("UNCHECKED_CAST")
    override fun find(usageId: String, seq: Int): StoredReply? =
        db.sql("SELECT request_hash, response_status, response_body FROM coupon_usage_commands WHERE usage_id = ? AND seq = ?")
            .params(usageId, seq).query { rs, _ ->
                StoredReply(rs.getString(1), rs.getInt(2), json.readValue(rs.getString(3), Map::class.java) as Map<String, Any?>)
            }.optional().orElse(null)

    override fun save(usageId: String, seq: Int, command: String, requestHash: String, code: Int, body: Map<String, Any?>, now: Instant) {
        db.sql(
            """INSERT INTO coupon_usage_commands(usage_id, seq, command, request_hash, response_status, response_body, created_at)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(usageId, seq, command, requestHash, code, json.writeValueAsString(body), now.ts()).update()
    }

    override fun list(usageId: String): List<CommandRecord> =
        db.sql("SELECT seq, command, response_status FROM coupon_usage_commands WHERE usage_id = ? ORDER BY seq").param(usageId)
            .query { rs, _ -> CommandRecord(rs.getInt(1), rs.getString(2), rs.getInt(3)) }.list()
}
