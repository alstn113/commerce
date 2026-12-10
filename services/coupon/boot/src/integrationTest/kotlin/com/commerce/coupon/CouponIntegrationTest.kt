package com.commerce.coupon

import com.commerce.coupon.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.support.ApiContract
import com.commerce.support.Containers
import com.commerce.support.DataCleaner
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.InternalService
import com.commerce.support.JwksStub
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.TestClockInitializer
import com.commerce.support.TopicReader
import com.commerce.support.valkeyCli
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.ApplicationContext
import org.springframework.context.annotation.Import
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(
    classes = [CouponApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "coupon.jobs-enabled=false",
        "coupon.kafka.consumer-backoff.initial=20ms",
        "coupon.kafka.consumer-backoff.max=200ms",
    ],
)
@Import(TestBeans::class)
@ActiveProfiles("test")
@ContextConfiguration(initializers = [TestClockInitializer::class])
abstract class CouponIntegrationTest {
    @Autowired lateinit var couponDatabase: JdbcClient

    @Autowired lateinit var environment: Environment

    @Autowired lateinit var applicationContext: ApplicationContext

    @Autowired lateinit var kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry

    @Autowired lateinit var faultyUsageResultPublisher: FaultyUsageResultPublisher

    val couponUrl: String
        get() {
            return "http://localhost:${environment.getProperty("local.server.port")}"
        }

    val couponApi by lazy { Http(contract = ApiContract.of("coupon")) { couponUrl } }

    val coupon: Http by lazy { couponApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN) }

    @BeforeEach
    fun clean() {
        KafkaSupport.awaitAssignedPartitions(kafkaListenerEndpointRegistry, COUPON_ASSIGNED_PARTITIONS)
        DataCleaner.clean(couponDatabase)
        Containers.valkey.valkeyCli("FLUSHALL")
        TestClock.reset()
        faultyUsageResultPublisher.reset()
    }

    fun template(
        name: String = "t",
        type: String = "FIXED",
        value: Long = 3000,
        min: Long = 10_000,
        maxIssue: Int = 100,
        validDays: Int? = null,
        maxDiscount: Long? = null,
        firstCome: Boolean = false,
    ): Long {
        val response = couponApi.asAdmin().post(
            path = "/api/v1/coupon-templates",
            body = mapOf(
                "name" to name,
                "discountType" to type,
                "discountValue" to value,
                "maxDiscount" to maxDiscount,
                "minOrderAmount" to min,
                "maxIssueCount" to maxIssue,
                "validDays" to (validDays ?: if (firstCome) FIRST_COME_VALID_DAYS else DEFAULT_VALID_DAYS),
                "firstCome" to firstCome,
            ),
        )
        return (response.map["templateId"] as Number).toLong()
    }

    fun issue(templateId: Long, userId: Long): HttpResult {
        return couponApi.asUser(userId).post("/api/v1/coupon-templates/$templateId/issue")
    }

    fun issued(templateId: Long, userId: Long): Long {
        return (issue(templateId = templateId, userId = userId).map["userCouponId"] as Number).toLong()
    }

    fun reserveRequest(
        userCouponId: Long,
        orderId: Long = 1,
        userId: Long = 1,
        amount: Long = 20_000,
    ): HttpResult {
        return coupon.post(
            path = "/internal/v1/coupons/$userCouponId/reserve",
            body = mapOf(
                "orderId" to orderId,
                "paymentAttemptId" to "attempt-$orderId",
                "userId" to userId,
                "finalOrderAmount" to amount,
            ),
        )
    }

    fun enter(templateId: Long, userId: Long): HttpResult {
        return couponApi.asUser(userId).post("/api/v1/coupon-templates/$templateId/entries")
    }

    fun redisCli(vararg arguments: String): String {
        return Containers.valkey.valkeyCli(*arguments)
    }

    fun couponStatus(userCouponId: Long): String {
        val (status, expiresAt) = couponDatabase
            .sql("SELECT status, expires_at FROM user_coupons WHERE id = ?")
            .param(userCouponId)
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getTimestamp(2).toInstant() }
            .single()
        if (status == "ISSUED" && !expiresAt.isAfter(TestClock.instant())) {
            return "EXPIRED"
        }
        return status
    }

    fun usageStatus(usageId: String): String? {
        return couponDatabase
            .sql("SELECT status FROM coupon_usages WHERE usage_id = ?")
            .param(usageId)
            .query(String::class.java)
            .optional()
            .orElse(null)
    }

    fun lockWaiters(table: String): Int {
        return couponDatabase
            .sql(
                """
                SELECT COUNT(*)
                FROM performance_schema.data_lock_waits waits
                JOIN performance_schema.data_locks locks ON locks.ENGINE_LOCK_ID = waits.BLOCKING_ENGINE_LOCK_ID
                WHERE locks.OBJECT_NAME = ?
                """.trimIndent(),
            ).param(table)
            .query(Int::class.java)
            .single()
    }

    fun topicReader(topic: String): TopicReader {
        return TopicReader(Containers.kafka.bootstrapServers, topic)
    }

    companion object {
        private const val COUPON_ASSIGNED_PARTITIONS = 6
        private const val DEFAULT_VALID_DAYS = 30

        // 선착순 접수 키의 만료 시각은 시험 시계로 계산하지만 Valkey는 실제 시각으로 지워서, 짧으면 실제 날짜가 지난 뒤 시험이 깨진다. 서버가 받는 최대값을 쓴다.
        private const val FIRST_COME_VALID_DAYS = 365

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { Containers.mysql.jdbcUrl }
            registry.add("spring.datasource.username") { Containers.mysql.username }
            registry.add("spring.datasource.password") { Containers.mysql.password }
            registry.add("spring.kafka.bootstrap-servers") { Containers.kafka.bootstrapServers }
            registry.add("spring.data.redis.host") { Containers.valkey.host }
            registry.add("spring.data.redis.port") { Containers.valkey.getMappedPort(Containers.VALKEY_PORT) }
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { JwksStub.jwkSetUri }
            registry.add("commerce.internal-service-token") { InternalService.TOKEN }
        }
    }
}
