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
    private val HTTP_ONLY_ARGS = arrayOf("--commerce.jobs-enabled=false", "--spring.kafka.listener.auto-startup=false")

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
        createEventTopics()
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

    // gateway는 서비스마다 주소 하나만 받고 둘째 주문 서버는 시험이 직접 부르고, 같은 DB라 첫째의 Flyway가 끝난 뒤에 띄움
    val orderUrls: List<String> = orderPorts.map { port -> "http://localhost:$port" }

    val displayUrls: List<String> = displayPorts.map { port -> "http://localhost:$port" }

    private val jwkSetUri = "$userUrl/.well-known/jwks.json"

    private val tossUrl = startFakeProvider("toss")
    val alimtalkUrl = startFakeProvider("alimtalk")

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
        "--notification.alimtalk.base-url=$alimtalkUrl",
        "--spring.data.redis.host=${redis.host}",
        "--spring.data.redis.port=${redis.getMappedPort(Containers.VALKEY_PORT)}",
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
            ) +
                arguments,
        ).start()
    }

    private fun startFakeProvider(provider: String): String {
        val process = ProcessBuilder("python3", System.getProperty("e2e.fake.$provider"), "--port", "0")
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroyForcibly() })
        val port = process.inputStream
            .bufferedReader()
            .readLine()
            ?.toIntOrNull()
        checkNotNull(port) { "$provider 모의 서버의 시작 포트를 읽을 수 없습니다" }
        return "http://127.0.0.1:$port"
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
            "--commerce.toss-base-url=$tossUrl",
            "--commerce.paying-reconcile-after=2s",
            "--commerce.unknown-reconcile-after=2s",
            "--commerce.relay-workers=2",
            "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=$jwkSetUri",
            // 둘째는 동시 주문 시험이 HTTP로만 부르므로 배치·소비자를 꺼 첫째의 파티션·대사를 가져가지 않게 함
            *if (index == 0) emptyArray() else HTTP_ONLY_ARGS,
            name = "order-${index + 1}",
            profiles = "test",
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
                "--commerce.rate-limit.order-write.replenish-rate=$replenishRate",
                "--commerce.rate-limit.order-write.burst-capacity=$burstCapacity",
                "--gateway.upstream.user=$userUrl",
                "--gateway.upstream.coupon=$couponUrl",
                "--gateway.upstream.notification=$notificationUrl",
                "--gateway.upstream.catalog=$catalogUrl",
                "--gateway.upstream.order=${orderUrls.first()}",
                "--gateway.upstream.display=${displayUrls.first()}",
            ),
        ).start()
    }

    private fun createDatabases() {
        DriverManager.getConnection(mysql.jdbcUrl, "root", "root").use { connection ->
            listOf("order_db", "coupon_db", "notification_db", "user_db", "display_db").forEach { database ->
                connection.createStatement().execute("CREATE DATABASE $database")
            }
        }
    }

    // 소비자가 먼저 뜨면 브로커가 파티션 1개로 자동 생성하고 소비자는 늘어난 파티션을 5분 뒤에야 알아, 운영처럼 토픽을 미리 만듦
    private fun createEventTopics() {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to kafka.bootstrapServers)).use { admin ->
            admin
                .createTopics(
                    listOf(
                        NewTopic("order-events", ORDER_EVENT_PARTITIONS, 1),
                        NewTopic("product-events", ORDER_EVENT_PARTITIONS, 1),
                    ),
                ).all()
                .get()
        }
    }
}
