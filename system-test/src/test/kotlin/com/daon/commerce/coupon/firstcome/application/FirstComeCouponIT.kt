package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.FirstComeResult
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import com.daon.commerce.coupon.firstcome.domain.FirstComeEntryStatus
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.Http
import com.daon.commerce.system.support.HttpResult
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.sql.Timestamp
import java.time.Duration

class FirstComeCouponIT : AbstractIntegrationTest() {
    private fun apiAs(userId: Long): Http {
        return couponApi.asUser(userId)
    }

    private fun enter(
        templateId: Long,
        userId: Long,
    ): HttpResult {
        return apiAs(userId).post("/coupon-templates/$templateId/entries")
    }

    private fun entryStatus(
        templateId: Long,
        userId: Long,
    ): Any? {
        return apiAs(userId).get("/coupon-templates/$templateId/entries/me").map["status"]
    }

    private fun issuedCount(templateId: Long): Int {
        return Env.couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single()
    }

    private fun statsCount(templateId: Long): Int {
        return Env.couponDatabase
            .sql("SELECT issue_count FROM coupon_template_stats WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single()
    }

    private fun republishFirstComeService(): RepublishFirstComeService {
        return Env.couponApp.getBean(RepublishFirstComeService::class.java)
    }

    private fun recover(templateId: Long) {
        val republishFirstComeService = republishFirstComeService()
        republishFirstComeService()
        enter(templateId, 999).map["code"] shouldBe "NOT_FIRST_COME"
        TestClock.advance(Duration.ofSeconds(31))
        republishFirstComeService()
    }

    private fun redisCli(vararg arguments: String) {
        Env.redis.execInContainer("redis-cli", *arguments)
    }

    @Test
    fun `한도 3에 20명이 동시에 응모하면 3명만 접수되고 큐를 거쳐 정확히 3장 발급된다`() {
        val templateId = template(maxIssue = 3, firstCome = true)
        val responses = concurrently(20) { index -> 100L + index to enter(templateId, 100L + index) }
        val winners = responses.filter { (_, response) -> response.status == 202 }.map { (userId, _) -> userId }
        winners.size shouldBe 3
        val losingCodes =
            responses
                .filter { (_, response) -> response.status != 202 }
                .map { (_, response) -> response.map["code"] }
        losingCodes.toSet() shouldBe setOf("SOLD_OUT")

        eventually {
            issuedCount(templateId) shouldBe 3
        }
        statsCount(templateId) shouldBe 3
        winners.map { userId -> entryStatus(templateId, userId) } shouldContainExactlyInAnyOrder List(3) { "ISSUED" }
        val loser = responses.first { (_, response) -> response.status != 202 }.first
        entryStatus(templateId, loser) shouldBe "NONE"
    }

    @Test
    fun `같은 사람이 두 번 응모하면 두 번째는 이미 응모로 거절한다`() {
        val templateId = template(maxIssue = 10, firstCome = true)
        enter(templateId, 1).status shouldBe 202
        enter(templateId, 1).map["code"] shouldBe "ALREADY_ENTERED"
        eventually {
            issuedCount(templateId) shouldBe 1
        }
    }

    @Test
    fun `선착순 쿠폰은 동기 발급으로 받을 수 없다`() {
        val templateId = template(maxIssue = 10, firstCome = true)
        issue(templateId, 1).map["code"] shouldBe "USE_FIRST_COME_ENTRY"
    }

    @Test
    fun `Redis 장애 조치로 순번이 예전 값으로 돌아가 한도보다 많이 접수돼도 DB가 막아 한도만큼만 발급하고 나머지는 거절로 남긴다`() {
        val templateId = template(maxIssue = 2, firstCome = true)
        (1L..2L).forEach { userId ->
            enter(templateId, userId).status shouldBe 202
        }
        eventually {
            issuedCount(templateId) shouldBe 2
        }
        redisCli("DEL", "coupon:first-come:{$templateId}:entries")
        redisCli("SET", "coupon:first-come:{$templateId}:count", "0")
        (3L..4L).forEach { userId ->
            enter(templateId, userId).status shouldBe 202
        }
        eventually {
            entryStatus(templateId, 3) shouldBe "REJECTED"
            entryStatus(templateId, 4) shouldBe "REJECTED"
        }
        issuedCount(templateId) shouldBe 2
        statsCount(templateId) shouldBe 2
    }

    @Test
    fun `접수됐는데 큐에 못 들어간 응모는 재발행 배치가 DB 접수 기록에서 다시 보내 발급한다`() {
        val templateId = template(maxIssue = 5, firstCome = true)
        val acceptedAt = Timestamp.from(TestClock.instant().minusSeconds(120))
        Env.couponDatabase
            .sql(
                """
                INSERT INTO first_come_entries(template_id, user_id, status, accepted_at, next_attempt_at)
                VALUES (?, 9, 'ACCEPTED', ?, ?)
                """.trimIndent(),
            ).params(templateId, acceptedAt, acceptedAt)
            .update()
        entryStatus(templateId, 9) shouldBe "PENDING"
        republishFirstComeService()() shouldBe 1
        eventually {
            entryStatus(templateId, 9) shouldBe "ISSUED"
        }
        republishFirstComeService()() shouldBe 0
    }

    @Test
    fun `Redis에 이벤트가 안 열렸으면 복구 배치가 DB 기준으로 다시 연다`() {
        val templateId = template(maxIssue = 5, firstCome = true)
        redisCli("DEL", "coupon:first-come:{$templateId}:max")
        enter(templateId, 1).map["code"] shouldBe "NOT_FIRST_COME"
        recover(templateId)
        enter(templateId, 1).status shouldBe 202
    }

    @Test
    fun `한 번 발급된 결과는 늦게 온 중복 처리가 거절로 덮지 않는다`() {
        val firstComeEntryRepository = Env.couponApp.getBean(FirstComeEntryRepository::class.java)
        val now = TestClock.instant()
        firstComeEntryRepository.decide(
            templateId = 1,
            userId = 1,
            status = FirstComeEntryStatus.ISSUED,
            userCouponId = 77,
            decidedAt = now,
        )
        firstComeEntryRepository.decide(
            templateId = 1,
            userId = 1,
            status = FirstComeEntryStatus.REJECTED,
            userCouponId = null,
            decidedAt = now,
        )
        firstComeEntryRepository.find(templateId = 1, userId = 1) shouldBe
            FirstComeResult(status = FirstComeEntryStatus.ISSUED, userCouponId = 77)
    }

    @Test
    fun `남의 명의로는 응모할 수 없다(토큰이 없으면 본문에 사용자를 넣어도 401)`() {
        val templateId = template(maxIssue = 5, firstCome = true)
        val anonymous = Http { Env.couponUrl }.withHeader("X-User-Id", "1")
        val response = anonymous.post("/coupon-templates/$templateId/entries", mapOf("userId" to 1))
        response.status shouldBe 401
        response.map["code"] shouldBe "UNAUTHORIZED"
        entryStatus(templateId = templateId, userId = 1) shouldBe "NONE"
    }

    @Test
    fun `Redis를 통째로 잃어도 DB 기준으로 다시 열어 한도를 넘는 접수를 받지 않는다`() {
        val templateId = template(maxIssue = 2, firstCome = true)
        (1L..2L).forEach { userId ->
            enter(templateId, userId).status shouldBe 202
        }
        redisCli(
            "DEL",
            "coupon:first-come:{$templateId}:max",
            "coupon:first-come:{$templateId}:entries",
            "coupon:first-come:{$templateId}:count",
        )
        recover(templateId)
        enter(templateId, 3).map["code"] shouldBe "SOLD_OUT"
        enter(templateId, 1).map["code"] shouldBe "ALREADY_ENTERED"
    }

    @Test
    fun `Redis엔 당첨인데 DB 접수가 없으면 같은 사람의 재시도로 이어서 접수한다`() {
        val templateId = template(maxIssue = 5, firstCome = true)
        redisCli("HSET", "coupon:first-come:{$templateId}:entries", "8", "0")
        redisCli("INCR", "coupon:first-come:{$templateId}:count")
        entryStatus(templateId, 8) shouldBe "NONE"
        enter(templateId, 8).status shouldBe 202
        eventually {
            entryStatus(templateId, 8) shouldBe "ISSUED"
        }
    }

    @Test
    fun `순번 키만 잃으면 0부터 세지 않고 닫았다가 복구 배치가 DB 기준으로 다시 연다`() {
        val templateId = template(maxIssue = 1, firstCome = true)
        enter(templateId, 1).status shouldBe 202
        redisCli("DEL", "coupon:first-come:{$templateId}:count")
        enter(templateId, 2).map["code"] shouldBe "NOT_FIRST_COME"
        recover(templateId)
        enter(templateId, 2).map["code"] shouldBe "SOLD_OUT"
    }

    @Test
    fun `당첨 기록 해시도 이벤트와 같은 시각에 만료된다`() {
        val templateId = template(maxIssue = 5, firstCome = true)
        enter(templateId, 1).status shouldBe 202

        fun expireTimeOf(key: String): Long {
            return Env.redis
                .execInContainer("redis-cli", "PEXPIRETIME", key)
                .stdout
                .trim()
                .toLong()
        }
        (expireTimeOf("coupon:first-come:{$templateId}:entries") > 0) shouldBe true
        expireTimeOf("coupon:first-come:{$templateId}:entries") shouldBe
            expireTimeOf("coupon:first-come:{$templateId}:max")
    }

    @Test
    fun `당첨 기록만 잃으면 닫았다가 복구 배치가 DB 기준으로 다시 연다`() {
        val templateId = template(maxIssue = 2, firstCome = true)
        enter(templateId, 1).status shouldBe 202
        eventually {
            entryStatus(templateId, 1) shouldBe "ISSUED"
        }
        redisCli("DEL", "coupon:first-come:{$templateId}:entries")
        enter(templateId, 1).map["code"] shouldBe "NOT_FIRST_COME"
        recover(templateId)
        enter(templateId, 1).map["code"] shouldBe "ALREADY_ENTERED"
        enter(templateId, 2).status shouldBe 202
    }
}
