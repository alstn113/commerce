package commerce.coupon

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.time.Instant

data class TemplateRequest(
    val name: String,
    val discountType: String,
    val discountValue: Long,
    val maxDiscount: Long? = null,
    val minOrderAmount: Long,
    val maxIssueCount: Int,
    val validDays: Int,
)

@Service
class IssueService(private val db: JdbcClient, private val clock: Clock) {

    @Transactional
    fun createTemplate(req: TemplateRequest): Long {
        require(req.discountType in setOf("FIXED", "RATE")) { "discountType" }
        db.sql(
            """INSERT INTO coupon_templates(name, discount_type, discount_value, max_discount, min_order_amount, max_issue_count, valid_days)
               VALUES (?, ?, ?, ?, ?, ?, ?)""",
        ).params(req.name, req.discountType, req.discountValue, req.maxDiscount, req.minOrderAmount, req.maxIssueCount, req.validDays).update()
        val id = db.sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
        db.sql("INSERT INTO coupon_template_stats(template_id, issue_count) VALUES (?, 0)").param(id).update()
        return id
    }

    /**
     * 49의 발급: 통계 행을 잠근 뒤 기존 발급 → 잔량 순으로 판정합니다.
     * 같은 템플릿의 발급은 이 잠금 아래에서 한 줄로 서므로, 기존 발급 확인과 수량 판정이 경쟁하지 않습니다.
     * UNIQUE(issue_key)는 잠금 규칙이 깨졌을 때의 마지막 방어선입니다.
     */
    @Transactional
    fun issue(templateId: Long, userId: Long): Result {
        val issued = db.sql("SELECT issue_count FROM coupon_template_stats WHERE template_id = ? FOR UPDATE")
            .param(templateId).query(Int::class.java).optional().orElse(null)
            ?: return Result.error(404, "TEMPLATE_NOT_FOUND")
        // 시각은 잠금을 얻은 뒤 읽습니다(49 §4-2 "알려진 차이"를 여기서는 처음부터 피함).
        val now = clock.instant()
        val t = db.sql("SELECT max_issue_count, valid_days FROM coupon_templates WHERE id = ?")
            .param(templateId).query { rs, _ -> rs.getInt(1) to rs.getInt(2) }.single()
        val issueKey = "$userId:$templateId"

        val existing = db.sql("SELECT id FROM user_coupons WHERE issue_key = ?")
            .param(issueKey).query(Long::class.java).optional().orElse(null)
        if (existing != null) return Result.error(409, "ALREADY_ISSUED", "userCouponId" to existing)
        if (issued >= t.first) return Result.error(409, "SOLD_OUT")

        db.sql("UPDATE coupon_template_stats SET issue_count = issue_count + 1 WHERE template_id = ?").param(templateId).update()
        val expiresAt = now.plus(Duration.ofDays(t.second.toLong()))
        val id = insertCoupon(userId, templateId, expiresAt, "ISSUE", issueKey, null, now)
        return Result.ok("userCouponId" to id, "expiresAt" to expiresAt.toString())
    }

    fun insertCoupon(
        userId: Long, templateId: Long, expiresAt: Instant, source: String,
        issueKey: String?, sourceUsageId: String?, now: Instant,
    ): Long {
        db.sql(
            """INSERT INTO user_coupons(user_id, template_id, status, expires_at, source, issue_key, source_usage_id, issued_at)
               VALUES (?, ?, 'ISSUED', ?, ?, ?, ?, ?)""",
        ).params(userId, templateId, expiresAt.ts(), source, issueKey, sourceUsageId, now.ts()).update()
        return db.sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
    }

    /** EXPIRED는 저장하지 않고 읽을 때 판정합니다(만료 배치 없이도 상태가 틀리지 않게). */
    fun coupons(userId: Long): List<Map<String, Any?>> {
        val now = clock.instant()
        return db.sql("SELECT id, template_id, status, holder_attempt_id, expires_at, source FROM user_coupons WHERE user_id = ? ORDER BY id")
            .param(userId).query { rs, _ ->
                val expiresAt = rs.getTimestamp("expires_at").toInstant()
                val status = rs.getString("status")
                mapOf(
                    "userCouponId" to rs.getLong("id"),
                    "templateId" to rs.getLong("template_id"),
                    "status" to if (status == "ISSUED" && !expiresAt.isAfter(now)) "EXPIRED" else status,
                    "holderAttemptId" to rs.getString("holder_attempt_id"),
                    "expiresAt" to expiresAt.toString(),
                    "source" to rs.getString("source"),
                )
            }.list()
    }
}

fun Instant.ts(): java.sql.Timestamp = java.sql.Timestamp.from(this)
