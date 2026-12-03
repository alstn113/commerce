package com.commerce.gateway

import com.commerce.support.Containers
import org.springframework.boot.WebApplicationType
import org.springframework.boot.builder.SpringApplicationBuilder
import java.net.ServerSocket
import java.nio.file.Files

object GatewayEnv {
    private const val OPEN_RATE = 1_000
    private const val STRICT_REPLENISH_RATE = 1
    private const val STRICT_BURST_CAPACITY = 2
    private const val MANAGEMENT_DISABLED = -1
    private const val MANAGEMENT_PORT_KEY = "management.server.port"
    private val SERVICES = listOf("user", "order", "coupon", "notification", "catalog", "display")

    val upstream = UpstreamStub().also { stub ->
        stub.route("/.well-known/jwks.json", 200, """{"keys":[]}""")
        stub.route("/api/v1/catalog/search", 400, """{"code":"BAD_REQUEST"}""")
        stub.route("/api/v1/catalog/popular", 400, """{"code":"BAD_REQUEST"}""")
    }

    val gatewayUrl: String by lazy {
        startGateway(redisPort = valkeyPort(), redisDatabase = 0, replenishRate = OPEN_RATE, burstCapacity = OPEN_RATE)
    }

    val strictGatewayUrl: String by lazy {
        startGateway(
            redisPort = valkeyPort(),
            redisDatabase = 1,
            replenishRate = STRICT_REPLENISH_RATE,
            burstCapacity = STRICT_BURST_CAPACITY,
        )
    }

    private val demoSeedConfig by lazy {
        Files
            .createTempFile("commerce-demo-test", ".json")
            .toFile()
            .also { file ->
                file.deleteOnExit()
                file.writeText("""{"first":41,"normal":72,"exhibition":9}""")
            }
    }

    val localGatewayUrl: String by lazy {
        startGateway(
            redisPort = valkeyPort(),
            redisDatabase = 0,
            replenishRate = OPEN_RATE,
            burstCapacity = OPEN_RATE,
            profile = "local",
        )
    }

    val gatewayWithoutRedisUrl: String by lazy {
        startGateway(
            redisPort = freePort(),
            redisDatabase = 0,
            replenishRate = STRICT_REPLENISH_RATE,
            burstCapacity = STRICT_BURST_CAPACITY,
        )
    }

    val managementPort: Int by lazy { freePort() }

    val managementGatewayUrl: String by lazy {
        startGateway(
            redisPort = valkeyPort(),
            redisDatabase = 0,
            replenishRate = OPEN_RATE,
            burstCapacity = OPEN_RATE,
            managementPort = managementPort,
        )
    }

    fun freePort(): Int {
        return ServerSocket(0).use { socket -> socket.localPort }
    }

    fun gatewayArguments(): Array<String> {
        return SERVICES
            .map { service -> "--gateway.upstream.$service=${upstream.url}" }
            .toTypedArray()
    }

    private fun valkeyPort(): Int {
        return Containers.valkey.getMappedPort(Containers.VALKEY_PORT)
    }

    private fun startGateway(
        redisPort: Int,
        redisDatabase: Int,
        replenishRate: Int,
        burstCapacity: Int,
        managementPort: Int = MANAGEMENT_DISABLED,
        profile: String? = null,
    ): String {
        val port = freePort()
        val rateLimits = listOf("account", "first-come", "catalog", "display", "order-write").flatMap { name ->
            listOf(
                "--commerce.rate-limit.$name.replenish-rate=$replenishRate",
                "--commerce.rate-limit.$name.burst-capacity=$burstCapacity",
            )
        }
        // 왜: 관리 하위 컨텍스트는 실행 인수보다 시스템 속성(시험 작업이 -1로 줌)을 먼저 읽어서 관리 포트를 여는 동안만 바꿈
        val previous = System.getProperty(MANAGEMENT_PORT_KEY)
        System.setProperty(MANAGEMENT_PORT_KEY, managementPort.toString())
        try {
            SpringApplicationBuilder(GatewayApplication::class.java)
                .web(WebApplicationType.REACTIVE)
                .run(
                    "--server.port=$port",
                    "--management.server.port=$managementPort",
                    "--spring.data.redis.host=${Containers.valkey.host}",
                    "--spring.data.redis.port=$redisPort",
                    "--spring.data.redis.database=$redisDatabase",
                    *rateLimits.toTypedArray(),
                    *listOfNotNull(profile?.let { name -> "--spring.profiles.active=$name" }).toTypedArray(),
                    *listOfNotNull(
                        if (profile ==
                            "local"
                        ) {
                            "--commerce.demo.seed-config=${demoSeedConfig.path}"
                        } else {
                            null
                        },
                    ).toTypedArray(),
                    *gatewayArguments(),
                )
        } finally {
            if (previous == null) {
                System.clearProperty(MANAGEMENT_PORT_KEY)
            } else {
                System.setProperty(MANAGEMENT_PORT_KEY, previous)
            }
        }
        return "http://localhost:$port"
    }
}
