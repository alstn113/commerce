package com.daon.commerce.e2e

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.coupon.CouponApplication
import com.daon.commerce.display.DisplayApplication
import com.daon.commerce.notification.NotificationApplication
import com.daon.commerce.order.OrderApplication
import com.daon.commerce.system.support.CatalogContainers
import com.daon.commerce.system.support.DisplayContainers
import com.daon.commerce.system.support.FaultyTossPayments
import com.daon.commerce.system.support.Http
import com.daon.commerce.user.UserApplication
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.springframework.web.client.ResourceAccessException
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.MySQLContainer
import org.testcontainers.kafka.KafkaContainer
import java.io.File
import java.net.ServerSocket
import java.sql.DriverManager
import java.time.Clock

object E2eEnv {
    private const val TEST_PROFILE = "test"
    private const val REDIS_PORT = 6379
    private const val ORDER_EVENT_PARTITIONS = 3
    private const val ORDER_SERVER_COUNT = 2
    private const val DISPLAY_SERVER_COUNT = 2
    private const val OPEN_RATE = 1_000
    private const val STRICT_REPLENISH_RATE = 1
    private const val STRICT_BURST_CAPACITY = 2
    private const val MANAGEMENT_DISABLED = -1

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

    val fakeTossPayments = FaultyTossPayments(Clock.systemUTC())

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

    private val couponContext = SpringApplicationBuilder(CouponApplication::class.java)
        .properties("spring.config.name=coupon")
        .profiles(TEST_PROFILE)
        .run(
            "--server.port=0",
            "--spring.datasource.url=${url("coupon_db")}",
            "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
            "--spring.data.redis.host=${redis.host}",
            "--spring.data.redis.port=${redis.getMappedPort(REDIS_PORT)}",
            "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
        ) as ServletWebServerApplicationContext

    val couponUrl: String = baseUrlOf(couponContext)

    val internalServiceToken: String = couponContext.environment.getRequiredProperty("commerce.internal-service-token")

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
                .properties("spring.config.name=order")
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

    private val displayRedis: GenericContainer<*> = DisplayContainers.displayRedis().also { container ->
        container.start()
    }

    val displayUrls: List<String> = (1..DISPLAY_SERVER_COUNT).map {
        baseUrlOf(
            SpringApplicationBuilder(DisplayApplication::class.java)
                .properties("spring.config.name=display")
                .profiles(TEST_PROFILE)
                .run(
                    "--server.port=0",
                    "--spring.datasource.url=${url("display_db")}",
                    "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
                    "--commerce.internal-service-token=$internalServiceToken",
                    "--display.order.base-url=${orderUrls.first()}",
                    "--spring.data.redis.host=${displayRedis.host}",
                    "--spring.data.redis.port=${displayRedis.getMappedPort(DisplayContainers.DISPLAY_REDIS_PORT)}",
                ) as ServletWebServerApplicationContext,
        )
    }

    private val catalogPort: Int = ServerSocket(0).use { socket -> socket.localPort }

    private val catalogOpenSearch: GenericContainer<*> by lazy {
        CatalogContainers.openSearch().also { container -> container.start() }
    }

    private val catalogRankingRedis: GenericContainer<*> by lazy {
        CatalogContainers.rankingRedis().also { container -> container.start() }
    }

    val catalogContext: ServletWebServerApplicationContext by lazy {
        val openSearchUrl = CatalogContainers.urlOf(catalogOpenSearch)
        val rankingRedisPort = catalogRankingRedis.getMappedPort(CatalogContainers.RANKING_REDIS_PORT)
        SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles(TEST_PROFILE)
            .run(
                "--server.port=$catalogPort",
                "--catalog.opensearch.uri=$openSearchUrl",
                "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
                "--catalog.ranking.order.base-url=${orderUrls.first()}",
                "--catalog.order.base-url=${orderUrls.first()}",
                "--spring.data.redis.host=${catalogRankingRedis.host}",
                "--spring.data.redis.port=$rankingRedisPort",
            ) as ServletWebServerApplicationContext
    }

    val catalogUrl: String by lazy { baseUrlOf(catalogContext) }

    val gatewayUrl: String = startGateway(
        name = "gateway",
        redisPort = redis.getMappedPort(REDIS_PORT),
        redisDatabase = 0,
        replenishRate = OPEN_RATE,
        burstCapacity = OPEN_RATE,
    )

    val strictGatewayUrl: String = startGateway(
        name = "strict-gateway",
        redisPort = redis.getMappedPort(REDIS_PORT),
        redisDatabase = 1,
        replenishRate = STRICT_REPLENISH_RATE,
        burstCapacity = STRICT_BURST_CAPACITY,
    )

    val gatewayWithoutRedisUrl: String = startGateway(
        name = "gateway-without-redis",
        redisPort = ServerSocket(0).use { socket -> socket.localPort },
        redisDatabase = 0,
        replenishRate = STRICT_REPLENISH_RATE,
        burstCapacity = STRICT_BURST_CAPACITY,
    )

    val managementPort: Int by lazy { ServerSocket(0).use { socket -> socket.localPort } }

    val managementGatewayUrl: String by lazy {
        startGateway(
            name = "management-gateway",
            redisPort = redis.getMappedPort(REDIS_PORT),
            redisDatabase = 0,
            replenishRate = OPEN_RATE,
            burstCapacity = OPEN_RATE,
            managementPort = managementPort,
        )
    }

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

    fun url(databaseName: String): String {
        val separator = if (mysql.jdbcUrl.contains('?')) "&" else "?"
        return mysql.jdbcUrl.replace("/order_db", "/$databaseName") +
            separator +
            "connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
    }

    private fun startGateway(
        name: String,
        redisPort: Int,
        redisDatabase: Int,
        replenishRate: Int,
        burstCapacity: Int,
        managementPort: Int = MANAGEMENT_DISABLED,
    ): String {
        val port = ServerSocket(0).use { socket -> socket.localPort }
        val orderInstances = orderUrls.mapIndexed { index, orderUrl ->
            "--spring.cloud.discovery.client.simple.instances.order[$index].uri=$orderUrl"
        }
        val displayInstances = displayUrls.mapIndexed { index, displayUrl ->
            "--spring.cloud.discovery.client.simple.instances.display[$index].uri=$displayUrl"
        }
        val command = listOf(
            File(System.getProperty("java.home"), "bin/java").path,
            "-jar",
            System.getProperty("gateway.jar"),
            "--server.port=$port",
            "--management.server.port=$managementPort",
            "--spring.data.redis.host=${redis.host}",
            "--spring.data.redis.port=$redisPort",
            "--spring.data.redis.database=$redisDatabase",
            "--commerce.rate-limit.account.replenish-rate=$replenishRate",
            "--commerce.rate-limit.account.burst-capacity=$burstCapacity",
            "--commerce.rate-limit.first-come.replenish-rate=$replenishRate",
            "--commerce.rate-limit.first-come.burst-capacity=$burstCapacity",
            "--commerce.rate-limit.catalog.replenish-rate=$replenishRate",
            "--commerce.rate-limit.catalog.burst-capacity=$burstCapacity",
            "--commerce.rate-limit.display.replenish-rate=$replenishRate",
            "--commerce.rate-limit.display.burst-capacity=$burstCapacity",
            "--spring.cloud.discovery.client.simple.instances.user[0].uri=$userUrl",
            "--spring.cloud.discovery.client.simple.instances.coupon[0].uri=$couponUrl",
            "--spring.cloud.discovery.client.simple.instances.notification[0].uri=$notificationUrl",
            "--spring.cloud.discovery.client.simple.instances.catalog[0].uri=http://localhost:$catalogPort",
        ) + orderInstances + displayInstances
        val processBuilder = ProcessBuilder(command)
            .redirectErrorStream(true)
            .redirectOutput(File("build/e2e-$name.log"))
        if (managementPort != MANAGEMENT_DISABLED) {
            processBuilder.environment().remove("MANAGEMENT_SERVER_PORT")
        }
        val process = processBuilder.start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroyForcibly() })
        val url = "http://localhost:$port"
        eventually {
            check(process.isAlive) { "$name 가 기동 중에 종료됨: build/e2e-$name.log" }
            isServingJwks(url) shouldBe true
        }
        return url
    }

    private fun isServingJwks(url: String): Boolean {
        return try {
            Http { url }.get("/.well-known/jwks.json").status == 200
        } catch (ignored: ResourceAccessException) {
            false
        }
    }

    private fun baseUrlOf(context: ServletWebServerApplicationContext): String {
        return "http://localhost:${context.webServer!!.port}"
    }
}
