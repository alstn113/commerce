package commerce.e2e

import commerce.coupon.CouponApplication
import commerce.notification.NotificationApplication
import commerce.order.OrderApplication
import commerce.order.payment.infra.tosspayments.FakeTossPayments
import commerce.user.UserApplication
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.MySQLContainer
import org.testcontainers.kafka.KafkaContainer
import java.sql.DriverManager
import java.time.Clock
import java.time.Duration

object E2eEnv {
    private const val TEST_PROFILE = "test"
    private const val REDIS_PORT = 6379
    private const val ORDER_EVENT_PARTITIONS = 3
    private const val ORDER_SERVER_COUNT = 2

    val mysql: MySQLContainer<*> = MySQLContainer("mysql:8.4")
        .withDatabaseName("order_db")
        .withUsername("root")
        .withPassword("root")
        .also { container -> container.start() }
        .also { container -> createDatabases(container) }

    val kafka: KafkaContainer = KafkaContainer("apache/kafka:4.1.1").also { container ->
        container.start()
        createOrderEventsTopic(container)
    }

    val redis: GenericContainer<*> = GenericContainer("redis:7.4-alpine")
        .withExposedPorts(REDIS_PORT)
        .also { container -> container.start() }

    val fakeTossPayments = FakeTossPayments(Clock.systemUTC(), Duration.ZERO)

    val userUrl: String = baseUrlOf(
        SpringApplicationBuilder(UserApplication::class.java)
            .properties("spring.config.name=user")
            .profiles(TEST_PROFILE)
            .run(
                "--server.port=0",
                "--spring.datasource.url=${url("user_db")}",
            ) as ServletWebServerApplicationContext,
    )

    private val jwkSetUri = "$userUrl/.well-known/jwks.json"

    val couponUrl: String = baseUrlOf(
        SpringApplicationBuilder(CouponApplication::class.java)
            .properties("spring.config.name=coupon")
            .profiles(TEST_PROFILE)
            .run(
                "--server.port=0",
                "--spring.datasource.url=${url("coupon_db")}",
                "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                "--spring.data.redis.host=${redis.host}",
                "--spring.data.redis.port=${redis.getMappedPort(REDIS_PORT)}",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
            ) as ServletWebServerApplicationContext,
    )

    val notificationUrl: String = baseUrlOf(
        SpringApplicationBuilder(NotificationApplication::class.java)
            .properties("spring.config.name=notification")
            .profiles(TEST_PROFILE)
            .run(
                "--server.port=0",
                "--spring.datasource.url=${url("notification_db")}",
                "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
            ) as ServletWebServerApplicationContext,
    )

    val orderUrls: List<String> = (1..ORDER_SERVER_COUNT).map {
        baseUrlOf(
            SpringApplicationBuilder(OrderApplication::class.java)
                .profiles(TEST_PROFILE)
                .initializers(
                    ApplicationContextInitializer<GenericApplicationContext> { context ->
                        context.beanFactory.registerSingleton("tossPayments", fakeTossPayments)
                    },
                ).run(
                    "--server.port=0",
                    "--spring.datasource.url=${url("order_db")}",
                    "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                    "--commerce.coupon-base-url=$couponUrl",
                    "--commerce.pay-limit=20s",
                    "--commerce.reconcile-after=2s",
                    "--commerce.relay-workers=2",
                    "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
                ) as ServletWebServerApplicationContext,
        )
    }

    private fun createDatabases(container: MySQLContainer<*>) {
        DriverManager.getConnection(container.jdbcUrl, "root", "root").use { connection ->
            connection.createStatement().execute("CREATE DATABASE coupon_db")
            connection.createStatement().execute("CREATE DATABASE notification_db")
            connection.createStatement().execute("CREATE DATABASE user_db")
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

    private fun url(databaseName: String): String {
        val separator = if (mysql.jdbcUrl.contains('?')) "&" else "?"
        return mysql.jdbcUrl.replace("/order_db", "/$databaseName") +
            separator +
            "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
    }

    private fun baseUrlOf(context: ServletWebServerApplicationContext): String {
        return "http://localhost:${context.webServer!!.port}"
    }
}
