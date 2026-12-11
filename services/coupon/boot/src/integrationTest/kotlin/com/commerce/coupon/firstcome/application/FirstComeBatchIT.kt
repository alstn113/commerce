package com.commerce.coupon.firstcome.application

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResult
import com.commerce.coupon.firstcome.infra.redis.RedisFirstComeIssueResultCache
import com.commerce.coupon.firstcome.presentation.consumer.FirstComeIssueListener
import com.commerce.support.KafkaSupport
import com.commerce.support.concurrently
import com.commerce.support.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.dao.DataAccessException
import org.springframework.dao.TransientDataAccessResourceException
import org.springframework.kafka.support.Acknowledgment
import java.util.concurrent.atomic.AtomicBoolean

@Import(FirstComeBatchIT.CacheConfiguration::class)
class FirstComeBatchIT : CouponIntegrationTest() {
    @Autowired lateinit var issueFirstComeBatchService: IssueFirstComeBatchService

    @Autowired lateinit var faultyCache: FailingCache

    @Autowired lateinit var firstComeIssueListener: FirstComeIssueListener

    @Test
    fun `중복을 제외하고 남은 수량만 접수 순서대로 발급한다`() {
        val template = template(firstCome = true, maxIssue = 3)
        issueFirstComeBatchService(template, listOf(1))
        val existing = resultId(template, 1)

        issueFirstComeBatchService(template, listOf(1, 4, 4, 2, 3, 1))

        countCoupons(template) shouldBe 3
        counter(template) shouldBe 3
        resultId(template, 1) shouldBe existing
        resultStatus(template, 4) shouldBe "ISSUED"
        resultStatus(template, 2) shouldBe "ISSUED"
        resultStatus(template, 3) shouldBe "REJECTED"
        issueFirstComeBatchService(template, listOf(1, 4, 2, 3))
        counter(template) shouldBe 3
    }

    @Test
    fun `같은 행사를 동시에 묶음 발급해도 중복 차감이나 초과 발급이 없다`() {
        val template = template(firstCome = true, maxIssue = 2)

        concurrently(2) { index ->
            issueFirstComeBatchService(template, listOf(1, 2L + index))
        }

        resultStatus(template, 1) shouldBe "ISSUED"
        listOf(2L, 3L).map { resultStatus(template, it) }.toSet() shouldBe setOf("ISSUED", "REJECTED")
        countCoupons(template) shouldBe 2
        counter(template) shouldBe 2
        results(template) shouldBe 3
    }

    @Test
    fun `두 번째 묶음 저장에 실패하면 해당 묶음만 롤백하고 재수신 때 중복 발급하지 않는다`() {
        val firstChunkSize = FirstComeIssueListener.MAX_ISSUE_BATCH_SIZE
        val total = firstChunkSize + 3
        val template = template(firstCome = true, maxIssue = total)
        val records = (1L..total.toLong()).map { user ->
            ConsumerRecord(
                FirstComeIssueListener.ISSUE_REQUESTS_TOPIC,
                0,
                user - 1,
                template.toString(),
                message(template, user),
            )
        }
        var acknowledgments = 0
        val ack = Acknowledgment { acknowledgments++ }
        couponDatabase
            .sql(
                """
                CREATE TRIGGER fail_batch_decision BEFORE INSERT ON first_come_issue_results
                FOR EACH ROW
                BEGIN
                    IF NEW.user_id = ${firstChunkSize + 2} THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced batch rollback';
                    END IF;
                END
                """.trimIndent(),
            ).update()
        try {
            shouldThrow<DataAccessException> { firstComeIssueListener.on(records, ack) }
            acknowledgments shouldBe 0
            countCoupons(template) shouldBe firstChunkSize
            counter(template) shouldBe firstChunkSize
            results(template) shouldBe firstChunkSize
            resultStatus(template, firstChunkSize + 1L) shouldBe null
        } finally {
            couponDatabase.sql("DROP TRIGGER fail_batch_decision").update()
        }

        firstComeIssueListener.on(records, ack)
        acknowledgments shouldBe 1

        countCoupons(template) shouldBe total
        counter(template) shouldBe total
        results(template) shouldBe total
    }

    @Test
    fun `DB 커밋 뒤 결과 캐시를 쓰지 못하면 다시 받아도 중복 발급하지 않는다`() {
        val template = template(firstCome = true, maxIssue = 2)
        faultyCache.failNextWrite.set(true)

        shouldThrow<TransientDataAccessResourceException> { issueFirstComeBatchService(template, listOf(1, 2)) }

        val first = resultId(template, 1)
        countCoupons(template) shouldBe 2
        cachedStatus(template, 1) shouldBe "NONE"

        issueFirstComeBatchService(template, listOf(1, 2))

        counter(template) shouldBe 2
        countCoupons(template) shouldBe 2
        resultId(template, 1) shouldBe first
        cachedStatus(template, 1) shouldBe "ISSUED"
        cachedStatus(template, 2) shouldBe "ISSUED"
    }

    @Test
    fun `정상 메시지 사이의 잘못된 메시지만 DLT로 보내고 앞뒤의 발급을 완료한다`() {
        val template = template(firstCome = true, maxIssue = 3)
        val topic = FirstComeIssueListener.ISSUE_REQUESTS_TOPIC
        val consumer = kafkaListenerEndpointRegistry.listenerContainers.single {
            it.groupId == FirstComeIssueListener.ISSUE_REQUESTS_GROUP
        }
        val bad = """{"schemaVersion":1,"templateId":$template,"userId":"invalid",""" +
            """"requestedAt":"2026-11-27T01:02:03Z"}"""
        topicReader("$topic.DLT").use { deadLetters ->
            consumer.stop()
            try {
                KafkaSupport.send(topic, template.toString(), message(template, 1))
                KafkaSupport.send(topic, template.toString(), bad)
                KafkaSupport.send(topic, template.toString(), message(template, 2))
            } finally {
                consumer.start()
            }

            deadLetters.valuesOf(template.toString(), count = 1) shouldBe listOf(bad)
            eventually {
                resultStatus(template, 1) shouldBe "ISSUED"
                cachedStatus(template, 2) shouldBe "ISSUED"
                KafkaSupport.consumerLag(FirstComeIssueListener.ISSUE_REQUESTS_GROUP, topic) shouldBe 0L
            }
        }
        countCoupons(template) shouldBe 2
        counter(template) shouldBe 2
    }

    @Test
    fun `결과 캐시 쓰기가 실패한 Kafka 요청은 다시 받아 화면 결과를 채운다`() {
        val template = template(firstCome = true, maxIssue = 1)
        faultyCache.failNextWrite.set(true)

        enter(template, 1).status shouldBe 202

        eventually {
            cachedStatus(template, 1) shouldBe "ISSUED"
            KafkaSupport.consumerLag(
                FirstComeIssueListener.ISSUE_REQUESTS_GROUP,
                FirstComeIssueListener.ISSUE_REQUESTS_TOPIC,
            ) shouldBe 0L
        }
        faultyCache.failNextWrite.get() shouldBe false
        counter(template) shouldBe 1
        countCoupons(template) shouldBe 1
        results(template) shouldBe 1
    }

    private fun message(template: Long, user: Long): String {
        return """{"schemaVersion":1,"templateId":$template,"userId":$user,"requestedAt":"2026-11-27T01:02:03Z"}"""
    }

    private fun cachedStatus(template: Long, user: Long): Any? {
        return couponApi.asUser(user).get("/api/v1/coupon-templates/$template/entries/me").map["status"]
    }

    private fun countCoupons(template: Long): Int {
        return couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE template_id = ?")
            .param(template)
            .query(Int::class.java)
            .single()
    }

    private fun counter(template: Long): Int {
        return couponDatabase
            .sql("SELECT issued_count FROM coupon_issuance_counters WHERE template_id = ?")
            .param(template)
            .query(Int::class.java)
            .single()
    }

    private fun results(template: Long): Int {
        return couponDatabase
            .sql("SELECT COUNT(*) FROM first_come_issue_results WHERE template_id = ?")
            .param(template)
            .query(Int::class.java)
            .single()
    }

    private fun resultId(template: Long, user: Long): Long {
        return couponDatabase
            .sql("SELECT user_coupon_id FROM first_come_issue_results WHERE template_id = ? AND user_id = ?")
            .params(template, user)
            .query(Long::class.java)
            .single()
    }

    private fun resultStatus(template: Long, user: Long): String? {
        return couponDatabase
            .sql("SELECT status FROM first_come_issue_results WHERE template_id = ? AND user_id = ?")
            .params(template, user)
            .query(String::class.java)
            .optional()
            .orElse(null)
    }

    @TestConfiguration(proxyBeanMethods = false)
    class CacheConfiguration {
        @Bean
        @Primary
        fun failingCache(cache: RedisFirstComeIssueResultCache): FailingCache {
            return FailingCache(cache)
        }
    }

    class FailingCache(private val cache: FirstComeIssueResultCache) : FirstComeIssueResultCache by cache {
        val failNextWrite = AtomicBoolean()

        override fun store(templateId: Long, userId: Long, result: FirstComeIssueResult) {
            if (failNextWrite.compareAndSet(true, false)) {
                throw TransientDataAccessResourceException("forced result cache failure")
            }
            cache.store(templateId, userId, result)
        }
    }
}
