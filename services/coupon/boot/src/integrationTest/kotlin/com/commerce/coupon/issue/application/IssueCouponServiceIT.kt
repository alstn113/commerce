package com.commerce.coupon.issue.application

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.support.Containers
import com.commerce.support.concurrently
import com.commerce.support.consistently
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.time.LocalDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class IssueCouponServiceIT : CouponIntegrationTest() {
    private fun lockStatsRow(connection: Connection, templateId: Long) {
        connection.autoCommit = false
        connection
            .createStatement()
            .executeQuery(
                "SELECT issued_count FROM coupon_issuance_counters WHERE template_id = $templateId FOR UPDATE",
            ).close()
    }

    private fun openCouponDbConnection(): Connection {
        return DriverManager.getConnection(
            Containers.mysql.jdbcUrl,
            Containers.mysql.username,
            Containers.mysql.password,
        )
    }

    @Test
    fun `발급과 만료 시각은 시험 시계의 UTC 시각 그대로 DATETIME에 저장된다`() {
        val userCouponId = issued(template(validDays = 30), 1)

        val (issuedAt, expiresAt) = couponDatabase
            .sql("SELECT issued_at, expires_at FROM user_coupons WHERE id = ?")
            .param(userCouponId)
            .query { resultSet, _ ->
                resultSet.getObject(1, LocalDateTime::class.java) to resultSet.getObject(2, LocalDateTime::class.java)
            }.single()

        issuedAt shouldBe LocalDateTime.parse("2026-11-26T03:00:00")
        expiresAt shouldBe LocalDateTime.parse("2026-12-26T03:00:00")
    }

    @Test
    fun `마지막 한 장에 10명이 몰리면 한 장만 발급한다`() {
        val templateId = template(maxIssue = 1)
        val codes =
            concurrently(10) { index ->
                val response = issue(templateId, 100L + index)
                if (response.status == 200) {
                    "OK"
                } else {
                    response.map["code"]
                }
            }
        codes shouldContainExactlyInAnyOrder listOf("OK") + List(9) { "SOLD_OUT" }
        couponDatabase.sql("SELECT COUNT(*) FROM user_coupons").query(Int::class.java).single() shouldBe 1
    }

    @Test
    fun `같은 사람이 동시에 10번 요청해도 한 장만 발급하고 나머지에는 기존 쿠폰 ID를 준다`() {
        val templateId = template()
        val responses = concurrently(10) { issue(templateId, 1) }
        responses.count { response -> response.status == 200 } shouldBe 1
        val userCouponId = responses.first { response -> response.status == 200 }.map["userCouponId"]
        responses
            .filter { response ->
                response.status != 200
            }.map { response -> response.map["userCouponId"] }
            .toSet() shouldBe
            setOf(userCouponId)
    }

    @Test
    fun `발급은 통계 행 잠금 뒤에 실제로 줄을 서고 잠금이 풀린 뒤 최신 값으로 판정한다`() {
        val templateId = template(maxIssue = 1)
        openCouponDbConnection().use { holder ->
            lockStatsRow(connection = holder, templateId = templateId)

            val issuing = CompletableFuture.supplyAsync { issue(templateId, 1) }
            eventually(10_000) {
                lockWaiters("coupon_issuance_counters") shouldBeGreaterThan 0
            }
            consistently(300) {
                issuing.isDone shouldBe false
            }

            holder
                .createStatement()
                .executeUpdate("UPDATE coupon_issuance_counters SET issued_count = 1 WHERE template_id = $templateId")
            holder.commit()

            val response = issuing.get(10, TimeUnit.SECONDS)
            response.map["code"] shouldBe "SOLD_OUT"
        }
    }

    @Test
    fun `매진된 템플릿은 통계 행 잠금을 기다리지 않고 바로 SOLD_OUT을 준다`() {
        val templateId = template(maxIssue = 1)
        issue(templateId, 1).status shouldBe 200
        openCouponDbConnection().use { holder ->
            lockStatsRow(connection = holder, templateId = templateId)
            val response = CompletableFuture.supplyAsync { issue(templateId, 2) }.get(3, TimeUnit.SECONDS)
            response.map["code"] shouldBe "SOLD_OUT"
            holder.rollback()
        }
    }
}
