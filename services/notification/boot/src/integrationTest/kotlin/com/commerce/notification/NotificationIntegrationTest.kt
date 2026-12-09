package com.commerce.notification

import com.commerce.notification.application.DispatchNotificationsService
import com.commerce.notification.infra.sender.FakeMessageVendorClient
import com.commerce.support.ApiContract
import com.commerce.support.Containers
import com.commerce.support.Contracts
import com.commerce.support.DataCleaner
import com.commerce.support.Http
import com.commerce.support.JwksStub
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.TestClockInitializer
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.UUID

@SpringBootTest(
    classes = [NotificationApplication::class, NotificationIntegrationTest.VendorConfig::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["notification.jobs-enabled=false"],
)
@ActiveProfiles("test")
@ContextConfiguration(initializers = [TestClockInitializer::class])
abstract class NotificationIntegrationTest {
    @Autowired lateinit var notificationDatabase: JdbcClient

    @Autowired lateinit var environment: Environment

    @Autowired lateinit var kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry

    @Autowired lateinit var circuitBreakerRegistry: CircuitBreakerRegistry

    @Autowired lateinit var fakeMessageVendorClient: FakeMessageVendorClient

    @Autowired lateinit var dispatchNotificationsService: DispatchNotificationsService

    val notificationApi by lazy {
        Http(
            contract = ApiContract.of("notification"),
        ) { "http://localhost:${environment.getProperty("local.server.port")}" }
    }

    @BeforeEach
    fun clean() {
        KafkaSupport.awaitAssignedPartitions(kafkaListenerEndpointRegistry, ORDER_EVENT_PARTITIONS)
        DataCleaner.clean(notificationDatabase)
        TestClock.reset()
        fakeMessageVendorClient.reset()
        circuitBreakerRegistry.allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    fun paidEvent(orderId: Long, userId: Long = 1, eventId: String = UUID.randomUUID().toString()): String {
        val objectMapper = jacksonObjectMapper()
        val event = objectMapper.readTree(Contracts.fixture("order-events/v1/ORDER_PAID.json")) as ObjectNode
        event.put("eventId", eventId)
        event.put("orderId", orderId)
        event.put("userId", userId)
        event.put("occurredAt", TestClock.instant().toString())
        return objectMapper.writeValueAsString(event)
    }

    fun publish(orderId: Long, payload: String) {
        KafkaSupport.send(topic = ORDER_EVENTS_TOPIC, key = orderId.toString(), value = payload)
    }

    fun consumerLag(): Long {
        return KafkaSupport.consumerLag(groupId = "notification", topic = ORDER_EVENTS_TOPIC)
    }

    fun inbox(orderId: Long): List<String?> {
        return notificationDatabase
            .sql("SELECT event_type FROM inbox WHERE order_id = ? ORDER BY received_at, occurred_at")
            .param(orderId)
            .query(String::class.java)
            .list()
    }

    fun notificationStatus(orderId: Long): List<Pair<String, String>> {
        return notificationDatabase
            .sql("SELECT event_type, status FROM notifications WHERE order_id = ? ORDER BY id")
            .param(orderId)
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getString(2) }
            .list()
    }

    @TestConfiguration(proxyBeanMethods = false)
    class VendorConfig {
        @Bean
        @Primary
        fun fakeVendor(): FakeMessageVendorClient {
            return FakeMessageVendorClient()
        }
    }

    companion object {
        const val ORDER_EVENTS_TOPIC = "order-events"
        private const val ORDER_EVENT_PARTITIONS = 3

        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            KafkaSupport.createTopic(ORDER_EVENTS_TOPIC, ORDER_EVENT_PARTITIONS)
            registry.add("spring.datasource.url") { Containers.mysql.jdbcUrl }
            registry.add("spring.datasource.username") { Containers.mysql.username }
            registry.add("spring.datasource.password") { Containers.mysql.password }
            registry.add("spring.data.redis.host") { Containers.valkey.host }
            registry.add("spring.data.redis.port") { Containers.valkey.getMappedPort(Containers.VALKEY_PORT) }
            registry.add("spring.kafka.bootstrap-servers") { Containers.kafka.bootstrapServers }
            registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri") { JwksStub.jwkSetUri }
        }
    }
}
