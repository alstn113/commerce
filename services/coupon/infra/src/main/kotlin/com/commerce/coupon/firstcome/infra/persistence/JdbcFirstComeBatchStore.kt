package com.commerce.coupon.firstcome.infra.persistence

import com.commerce.coupon.common.domain.issueKeyOf
import com.commerce.coupon.firstcome.application.FirstComeBatchStore
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.domain.FirstComeIssueResultStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Timestamp
import java.time.Instant

@Repository
class JdbcFirstComeBatchStore(private val jdbc: JdbcClient) : FirstComeBatchStore {
    override fun findResults(templateId: Long, userIds: List<Long>): Map<Long, FirstComeIssueResult> {
        return jdbc
            .sql(
                """
                SELECT user_id, status, user_coupon_id FROM first_come_issue_results
                WHERE template_id = :template AND user_id IN (:userIds)
                """.trimIndent(),
            ).param("template", templateId)
            .param("userIds", userIds)
            .query { row, _ ->
                val status = FirstComeIssueResultStatus.valueOf(row.getString("status"))
                row.getLong("user_id") to
                    FirstComeIssueResult(status, row.getObject("user_coupon_id", Long::class.javaObjectType))
            }.list()
            .toMap()
    }

    override fun insertCoupons(
        templateId: Long,
        userIds: List<Long>,
        expiresAt: Instant,
        now: Instant,
    ): Map<Long, Long> {
        val keys = userIds.map { user -> issueKeyOf(userId = user, templateId = templateId) }
        val values = userIds.indices.joinToString(
            ", ",
        ) { index -> "(:template, :user$index, 'ISSUED', :expires, 'ISSUE', :key$index, :now)" }
        val insert = jdbc
            .sql(
                """
                INSERT INTO user_coupons(template_id, user_id, status, expires_at, source, issue_key, issued_at)
                VALUES $values
                """.trimIndent(),
            ).param("template", templateId)
            .param("expires", Timestamp.from(expiresAt))
            .param("now", Timestamp.from(now))
        userIds.forEachIndexed { index, user -> insert.param("user$index", user).param("key$index", keys[index]) }
        check(insert.update() == userIds.size)
        val issued = jdbc
            .sql("SELECT user_id, id FROM user_coupons WHERE issue_key IN (:keys)")
            .param("keys", keys)
            .query { row, _ -> row.getLong("user_id") to row.getLong("id") }
            .list()
            .toMap()
        check(issued.keys == userIds.toSet())
        return issued
    }

    override fun incrementIssuedCount(templateId: Long, quantity: Int) {
        val changed = jdbc
            .sql(
                """
                UPDATE coupon_issuance_counters
                SET issued_count = issued_count + :quantity
                WHERE template_id = :template
                  AND issued_count + :quantity <= (SELECT max_issue_count FROM coupon_templates WHERE id = :template)
                """.trimIndent(),
            ).param("template", templateId)
            .param("quantity", quantity)
            .update()
        check(changed == 1)
    }

    override fun insertResults(templateId: Long, results: Map<Long, FirstComeIssueResult>, now: Instant) {
        val rows = results.entries.toList()
        val values = rows.indices.joinToString(
            ", ",
        ) { index -> "(:template, :user$index, :status$index, :coupon$index, :now)" }
        val insert = jdbc
            .sql(
                """
                INSERT INTO first_come_issue_results(template_id, user_id, status, user_coupon_id, decided_at)
                VALUES $values
                """.trimIndent(),
            ).param("template", templateId)
            .param("now", Timestamp.from(now))
        rows.forEachIndexed { index, (user, result) ->
            insert
                .param(
                    "user$index",
                    user,
                ).param("status$index", result.status.name)
                .param("coupon$index", result.userCouponId)
        }
        check(insert.update() == results.size)
    }
}
