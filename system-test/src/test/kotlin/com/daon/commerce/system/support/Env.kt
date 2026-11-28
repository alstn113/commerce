package com.daon.commerce.system.support

import com.daon.commerce.coupon.CouponApplication
import com.daon.commerce.coupon.usage.infra.kafka.KafkaUsageResultPublisher
import com.daon.commerce.notification.NotificationApplication
import com.daon.commerce.user.UserApplication
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.beans.factory.config.BeanDefinitionCustomizer
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.MySQLContainer
import org.testcontainers.kafka.KafkaContainer
import java.sql.DriverManager
import java.time.Duration
import java.util.function.Supplier

object Env {
    const val TEST_PROFILE = "test"
    private const val REDIS_PORT = 6379
    private const val ORDER_EVENT_PARTITIONS = 3
    private const val COUPON_ASSIGNED_PARTITIONS = 6
    private const val PARTITION_WAIT_MILLIS = 200L
    private val partitionWaitTimeout = Duration.ofSeconds(60)

    val mysql: MySQLContainer<*> = MySQLContainer("mysql:8.4")
        .withDatabaseName("order_db")
        .withUsername("root")
        .withPassword("root")
        .also { container -> container.start() }
        .also { container -> createDatabases(container) }

    val redis: GenericContainer<*> = GenericContainer("redis:7.4-alpine")
        .withExposedPorts(REDIS_PORT)
        .also { container -> container.start() }

    val kafka: KafkaContainer = KafkaContainer("apache/kafka:4.1.1").also { container ->
        container.start()
        createOrderEventsTopic(container)
    }

    fun url(databaseName: String): String {
        val separator = if (mysql.jdbcUrl.contains('?')) "&" else "?"
        return mysql.jdbcUrl.replace("/order_db", "/$databaseName") +
            separator +
            "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
    }

    val userApp: ServletWebServerApplicationContext = SpringApplicationBuilder(UserApplication::class.java)
        .properties("spring.config.name=user")
        .profiles(TEST_PROFILE)
        .run(
            "--server.port=0",
            "--spring.datasource.url=${url("user_db")}",
        ) as ServletWebServerApplicationContext

    val userUrl = "http://localhost:${userApp.webServer!!.port}"

    val jwkSetUri = "$userUrl/.well-known/jwks.json"

    val couponApp: ServletWebServerApplicationContext = (
        SpringApplicationBuilder(CouponApplication::class.java)
            .properties("spring.config.name=coupon")
            .profiles(TEST_PROFILE)
            .initializers(testClockInitializer(), faultyUsageResultPublisherInitializer())
            .run(
                "--server.port=0",
                "--spring.datasource.url=${url("coupon_db")}",
                "--coupon.jobs-enabled=false",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
                "--coupon.first-come.admit-per-second=3",
                "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                "--spring.data.redis.host=${redis.host}",
                "--spring.data.redis.port=${redis.getMappedPort(REDIS_PORT)}",
            ) as ServletWebServerApplicationContext
        ).also { context -> awaitAssignedPartitions(registryOf(context), COUPON_ASSIGNED_PARTITIONS) }

    val couponUrl = "http://localhost:${couponApp.webServer!!.port}"

    val internalServiceToken: String = couponApp.environment.getRequiredProperty("commerce.internal-service-token")

    val notificationApp: ServletWebServerApplicationContext = (
        SpringApplicationBuilder(NotificationApplication::class.java)
            .properties("spring.config.name=notification")
            .profiles(TEST_PROFILE)
            .initializers(testClockInitializer())
            .run(
                "--server.port=0",
                "--spring.datasource.url=${url("notification_db")}",
                "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                "--notification.jobs-enabled=false",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
            ) as ServletWebServerApplicationContext
        ).also { context -> awaitAssignedPartitions(registryOf(context), ORDER_EVENT_PARTITIONS) }

    val notificationDatabase: JdbcClient =
        JdbcClient.create(DriverManagerDataSource(url("notification_db"), "root", "root"))

    val userDatabase: JdbcClient = JdbcClient.create(DriverManagerDataSource(url("user_db"), "root", "root"))

    val couponDatabase: JdbcClient = JdbcClient.create(DriverManagerDataSource(url("coupon_db"), "root", "root"))

    private fun createDatabases(container: MySQLContainer<*>) {
        DriverManager.getConnection(container.jdbcUrl, "root", "root").use { connection ->
            connection.createStatement().execute("CREATE DATABASE coupon_db")
            connection.createStatement().execute("CREATE DATABASE notification_db")
            connection.createStatement().execute("CREATE DATABASE user_db")
            connection.createStatement().execute("CREATE DATABASE display_db")
        }
    }

    private fun createOrderEventsTopic(container: KafkaContainer) {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to container.bootstrapServers)).use { admin ->
            admin
                .createTopics(listOf(NewTopic("order-events", ORDER_EVENT_PARTITIONS, 1)))
                .all()
                .get()
        }
    }

    private fun testClockInitializer(): ApplicationContextInitializer<GenericApplicationContext> {
        return ApplicationContextInitializer<GenericApplicationContext> { context ->
            context.beanFactory.registerSingleton("clock", TestClock)
        }
    }

    private fun faultyUsageResultPublisherInitializer(): ApplicationContextInitializer<GenericApplicationContext> {
        return ApplicationContextInitializer<GenericApplicationContext> { context ->
            context.registerBean(
                FaultyUsageResultPublisher::class.java,
                Supplier { FaultyUsageResultPublisher(context.getBean(KafkaUsageResultPublisher::class.java)) },
                BeanDefinitionCustomizer { definition -> definition.isPrimary = true },
            )
        }
    }

    fun awaitAssignedPartitions(registry: KafkaListenerEndpointRegistry, expectedPartitions: Int) {
        val deadline = System.nanoTime() + partitionWaitTimeout.toNanos()
        while (assignedPartitionCount(registry) < expectedPartitions && System.nanoTime() < deadline) {
            Thread.sleep(PARTITION_WAIT_MILLIS)
        }
        check(assignedPartitionCount(registry) >= expectedPartitions) {
            "expected $expectedPartitions assigned partitions within $partitionWaitTimeout " +
                "but got ${assignedPartitionCount(registry)}"
        }
    }

    private fun registryOf(context: ServletWebServerApplicationContext): KafkaListenerEndpointRegistry {
        return context.getBean(KafkaListenerEndpointRegistry::class.java)
    }

    private fun assignedPartitionCount(registry: KafkaListenerEndpointRegistry): Int {
        return registry.listenerContainers.sumOf { container -> container.assignedPartitions?.size ?: 0 }
    }
}
