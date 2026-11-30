package com.commerce.e2e

import com.commerce.support.Containers
import com.commerce.support.Http
import com.commerce.support.InternalService
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.testcontainers.containers.GenericContainer
import java.io.File
import java.net.ServerSocket
import java.sql.DriverManager

object E2eEnv {
    private const val ORDER_EVENT_PARTITIONS = 3
    private const val ORDER_SERVER_COUNT = 2
    private const val DISPLAY_SERVER_COUNT = 2
    private const val OPEN_RATE = 1_000
    private const val STRICT_REPLENISH_RATE = 1
    private const val STRICT_BURST_CAPACITY = 2
    private const val MANAGEMENT_DISABLED = -1
    private const val CATALOG_RANKING_REDIS_MAX_MEMORY = "256mb"
    private const val DISPLAY_REDIS_MAX_MEMORY = "64mb"
    private const val RANKING_REBUILD_INTERVAL = "5s"
    private const val RANKING_REBUILD_CHECK_INTERVAL = "1s"

    val internalServiceToken: String = InternalService.TOKEN

    val mysql
        get() = Containers.mysql

    val kafka
        get() = Containers.kafka

    private val redis: GenericContainer<*>
        get() = Containers.valkey

    private val displayRedis: GenericContainer<*> =
        Containers.valkeyWithMemoryLimit(DISPLAY_REDIS_MAX_MEMORY, "allkeys-lru")

    private val catalogRankingRedis: GenericContainer<*> =
        Containers.valkeyWithMemoryLimit(CATALOG_RANKING_REDIS_MAX_MEMORY, "noeviction")

    init {
        startE2eContainers(displayRedis = displayRedis, rankingRedis = catalogRankingRedis)
        createDatabases()
        createOrderEventsTopic()
    }

    private val orderPorts = List(ORDER_SERVER_COUNT) { freePort() }
    private val displayPorts = List(DISPLAY_SERVER_COUNT) { freePort() }

    private val userPort = freePort()
    private val couponPort = freePort()
    private val notificationPort = freePort()
    private val catalogPort = freePort()

    val userUrl = "http://localhost:$userPort"
    val couponUrl = "http://localhost:$couponPort"
    val notificationUrl = "http://localhost:$notificationPort"
    val catalogUrl = "http://localhost:$catalogPort"

    // 왜: 가짜 PG가 주문 서버마다 따로라 gateway 뒤에는 첫째만 두고, 둘째는 동시 주문 시험이 직접 부름
    val orderUrls: List<String> = orderPorts.map { port -> "http://localhost:$port" }
    val displayUrls: List<String> = displayPorts.map { port -> "http://localhost:$port" }

    private val jwkSetUri = "$userUrl/.well-known/jwks.json"

    val user: ServiceProcess = service(
        service = "user",
        port = userPort,
        "--spring.datasource.url=${url("user_db")}",
    )

    val coupon: ServiceProcess = service(
        service = "coupon",
        port = couponPort,
        "--spring.datasource.url=${url("coupon_db")}",
        "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
        "--spring.data.redis.host=${redis.host}",
        "--spring.data.redis.port=${redis.getMappedPort(Containers.VALKEY_PORT)}",
        "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
    )

    val notification: ServiceProcess = service(
        service = "notification",
        port = notificationPort,
        "--spring.datasource.url=${url("notification_db")}",
        "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
        "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
    )

    val order: ServiceProcess = orderServer(index = 0)

    val display: ServiceProcess = displayServer(index = 0)

    val catalog: ServiceProcess = service(
        service = "catalog",
        port = catalogPort,
        "--catalog.opensearch.uri=${Containers.openSearchUrl}",
        "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
        "--catalog.ranking.order.base-url=${orderUrls.first()}",
        "--catalog.order.base-url=${orderUrls.first()}",
        "--catalog.ranking.rebuild-interval=$RANKING_REBUILD_INTERVAL",
        "--catalog.ranking.rebuild-check-interval=$RANKING_REBUILD_CHECK_INTERVAL",
        "--spring.data.redis.host=${catalogRankingRedis.host}",
        "--spring.data.redis.port=${catalogRankingRedis.getMappedPort(Containers.VALKEY_PORT)}",
    )

    private val gateway = gatewayServer(
        name = "gateway",
        redisPort = redis.getMappedPort(Containers.VALKEY_PORT),
        redisDatabase = 0,
        replenishRate = OPEN_RATE,
        burstCapacity = OPEN_RATE,
    )

    private val strictGateway = gatewayServer(
        name = "strict-gateway",
        redisPort = redis.getMappedPort(Containers.VALKEY_PORT),
        redisDatabase = 1,
        replenishRate = STRICT_REPLENISH_RATE,
        burstCapacity = STRICT_BURST_CAPACITY,
    )

    private val gatewayWithoutRedis = gatewayServer(
        name = "gateway-without-redis",
        redisPort = freePort(),
        redisDatabase = 0,
        replenishRate = STRICT_REPLENISH_RATE,
        burstCapacity = STRICT_BURST_CAPACITY,
    )

    val gatewayUrl: String = gateway.url
    val strictGatewayUrl: String = strictGateway.url
    val gatewayWithoutRedisUrl: String = gatewayWithoutRedis.url

    init {
        listOf(user, coupon, notification, order, display, catalog, gateway, strictGateway, gatewayWithoutRedis)
            .forEach { process -> process.awaitStarted() }
    }

    // 왜: 같은 DB를 쓰는 둘째 서버는 첫째의 Flyway 마이그레이션이 끝난 뒤에 띄움
    private val secondOrder: ServiceProcess = orderServer(index = 1)

    private val secondDisplay: ServiceProcess = displayServer(index = 1)

    init {
        listOf(secondOrder, secondDisplay).forEach { process -> process.awaitStarted() }
    }

    val fakePg = FakePg(Http { orderUrls.first() })

    fun url(databaseName: String): String {
        return mysql.jdbcUrl.replace("/${mysql.databaseName}", "/$databaseName")
    }

    fun freePort(): Int {
        return ServerSocket(0).use { socket -> socket.localPort }
    }

    fun service(
        service: String,
        port: Int,
        vararg arguments: String,
        name: String = service,
        profiles: String = "test",
    ): ServiceProcess {
        val config = File("src/test/resources/e2e/$service-test.yml").absolutePath
        return ServiceProcess(
            name = name,
            jar = jarOf(service),
            port = port,
            managementPort = freePort(),
            arguments = listOf(
                "--spring.profiles.active=$profiles",
                "--spring.config.additional-location=optional:file:$config",
            ) + arguments,
        ).start()
    }

    private fun jarOf(service: String): String {
        return checkNotNull(System.getProperty("e2e.jar.$service")) { "e2e.jar.$service 시스템 속성이 없습니다" }
    }

    private fun orderServer(index: Int): ServiceProcess {
        return service(
            service = "order",
            port = orderPorts[index],
            "--spring.datasource.url=${url("order_db")}",
            "--spring.kafka.bootstrap-servers=${kafka.bootstrapServers}",
            "--commerce.coupon-base-url=$couponUrl",
            "--commerce.pay-limit=20s",
            "--commerce.reconcile-after=2s",
            "--commerce.relay-workers=2",
            "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
            name = "order-${index + 1}",
            profiles = if (index == 0) "test" else "test,api",
        )
    }

    private fun displayServer(index: Int): ServiceProcess {
        return service(
            service = "display",
            port = displayPorts[index],
            "--spring.datasource.url=${url("display_db")}",
            "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
            "--commerce.internal-service-token=$internalServiceToken",
            "--display.order.base-url=${orderUrls.first()}",
            "--spring.data.redis.host=${displayRedis.host}",
            "--spring.data.redis.port=${displayRedis.getMappedPort(Containers.VALKEY_PORT)}",
            name = "display-${index + 1}",
        )
    }

    private fun gatewayServer(
        name: String,
        redisPort: Int,
        redisDatabase: Int,
        replenishRate: Int,
        burstCapacity: Int,
    ): ServiceProcess {
        val displayInstances = displayUrls.mapIndexed { index, displayUrl ->
            "--spring.cloud.discovery.client.simple.instances.display[$index].uri=$displayUrl"
        }
        return ServiceProcess(
            name = name,
            jar = jarOf("gateway"),
            port = freePort(),
            managementPort = MANAGEMENT_DISABLED,
            arguments = listOf(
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
                "--spring.cloud.discovery.client.simple.instances.catalog[0].uri=$catalogUrl",
                "--spring.cloud.discovery.client.simple.instances.order[0].uri=${orderUrls.first()}",
            ) + displayInstances,
        ).start()
    }

    private fun createDatabases() {
        DriverManager.getConnection(mysql.jdbcUrl, "root", "root").use { connection ->
            listOf("order_db", "coupon_db", "notification_db", "user_db", "display_db").forEach { database ->
                connection.createStatement().execute("CREATE DATABASE $database")
            }
        }
    }

    private fun createOrderEventsTopic() {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to kafka.bootstrapServers)).use { admin ->
            admin
                .createTopics(listOf(NewTopic("order-events", ORDER_EVENT_PARTITIONS, 1)))
                .all()
                .get()
        }
    }
}
