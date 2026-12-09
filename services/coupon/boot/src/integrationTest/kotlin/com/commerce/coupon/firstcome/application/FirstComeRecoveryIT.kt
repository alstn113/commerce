package com.commerce.coupon.firstcome.application

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.firstcome.infra.redis.FirstComeRedisKeys
import com.commerce.coupon.firstcome.presentation.scheduler.RepublishIssueRequestsScheduler
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.test.context.TestPropertySource

@Import(FirstComeRecoveryTestConfig::class)
@TestPropertySource(properties = ["coupon.first-come.republish-grace=0s"])
class FirstComeRecoveryIT : CouponIntegrationTest() {
    @Autowired lateinit var firstComeGate: FirstComeGate

    @Autowired lateinit var scheduler: RepublishIssueRequestsScheduler

    @Autowired lateinit var faults: FirstComeRecoveryFaults

    @Test
    fun `API가 발행 전에 중단돼도 행사가 끝난 뒤 남은 요청을 복구한다`() {
        val templateId = template(maxIssue = 1, firstCome = true)
        val stream = FirstComeRedisKeys.issueRequests(templateId)
        val otherTemplate = template(maxIssue = 1, firstCome = true)
        redisCli("SET", FirstComeRedisKeys.issueRequests(otherTemplate), "wrong type")
        firstComeGate.enter(templateId, 1, TestClock.instant())

        redisCli("XLEN", stream).trim() shouldBe "1"
        redisCli("PTTL", stream).trim() shouldBe "-1"
        redisCli(
            "DEL",
            FirstComeRedisKeys.limit(templateId),
            FirstComeRedisKeys.takenCount(templateId),
            FirstComeRedisKeys.entries(templateId),
        )
        resultStatus(templateId) shouldBe "NONE"
        scheduler.republish()

        eventually { resultStatus(templateId) shouldBe "ISSUED" }
        redisCli("EXISTS", stream).trim() shouldBe "0"
        assertSingleIssue(templateId)
    }

    @Test
    fun `Kafka가 저장했지만 ACK를 잃으면 503 뒤 재발행되어도 한 장만 발급한다`() {
        val templateId = template(maxIssue = 2, firstCome = true)
        val stream = FirstComeRedisKeys.issueRequests(templateId)
        topicReader("coupon-issue-requests").use { requests ->
            faults.loseNextKafkaAck.set(true)
            val response = enter(templateId, 1)
            response.status shouldBe 503
            response.map["code"] shouldBe "ACCEPT_UNAVAILABLE"
            redisCli("XLEN", stream).trim() shouldBe "1"

            scheduler.republish()

            val messages = requests.valuesOf(templateId.toString(), count = 2)
            messages.size shouldBe 2
            messages.distinct().size shouldBe 1
        }
        awaitIssueConsumption(templateId)
        redisCli("EXISTS", stream).trim() shouldBe "0"
        redisCli("GET", FirstComeRedisKeys.takenCount(templateId)).trim() shouldBe "1"
        assertSingleIssue(templateId)
    }

    @Test
    fun `Kafka ACK 뒤 Redis 정리가 실패해도 202로 응답하고 다시 발행해도 한 장만 발급한다`() {
        val templateId = template(maxIssue = 2, firstCome = true)
        val stream = FirstComeRedisKeys.issueRequests(templateId)
        topicReader("coupon-issue-requests").use { requests ->
            faults.failNextCleanup.set(true)
            enter(templateId, 1).status shouldBe 202
            redisCli("XLEN", stream).trim() shouldBe "1"

            scheduler.republish()

            val messages = requests.valuesOf(templateId.toString(), count = 2)
            messages.size shouldBe 2
            messages.distinct().size shouldBe 1
        }
        awaitIssueConsumption(templateId)
        redisCli("EXISTS", stream).trim() shouldBe "0"
        assertSingleIssue(templateId)
    }

    @Test
    fun `잘못된 Stream 때문에 XADD가 실패하면 자리를 차감하지 않는다`() {
        val templateId = template(maxIssue = 1, firstCome = true)
        redisCli("SET", FirstComeRedisKeys.issueRequests(templateId), "wrong type")

        val response = enter(templateId, 1)
        response.status shouldBe 503
        response.map["code"] shouldBe "GATE_UNAVAILABLE"
        redisCli("GET", FirstComeRedisKeys.takenCount(templateId)).trim() shouldBe "0"
        redisCli("EXISTS", FirstComeRedisKeys.entries(templateId)).trim() shouldBe "0"
        resultStatus(templateId) shouldBe "NONE"
    }

    private fun awaitIssueConsumption(templateId: Long) {
        eventually {
            resultStatus(templateId) shouldBe "ISSUED"
            KafkaSupport.consumerLag("coupon-issuer", "coupon-issue-requests") shouldBe 0
        }
    }

    private fun resultStatus(templateId: Long): Any? {
        val response = couponApi.asUser(1).get("/api/v1/coupon-templates/$templateId/entries/me")
        return response.map["status"]
    }

    private fun assertSingleIssue(templateId: Long) {
        couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single() shouldBe 1
        couponDatabase
            .sql("SELECT issued_count FROM coupon_issuance_counters WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single() shouldBe 1
    }
}
