package com.commerce.support

import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.images.builder.ImageFromDockerfile
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mysql.MySQLContainer
import java.time.Duration

object Containers {
    const val VALKEY_PORT = 6379
    const val OPENSEARCH_PORT = 9200
    private const val OPENSEARCH_HEAP = "-Xms512m -Xmx512m"
    private const val NO_INFORMATION_SCHEMA_CACHE = "--information_schema_stats_expiry=0"
    private val openSearchStartupTimeout = Duration.ofMinutes(5)

    val mysql: MySQLContainer by lazy {
        MySQLContainer(Images.mysql)
            .withCommand(NO_INFORMATION_SCHEMA_CACHE)
            .also { container ->
                val cpuQuota = System.getenv("COMMERCE_COUPON_MYSQL_CPU_QUOTA")?.toLong() ?: 150_000L
                constrainCouponLoad(container, cpuQuota, 1_536)
            }.withDatabaseName("test_db")
            .withUsername("root")
            .withPassword("root")
            .withUrlParam("connectionTimeZone", "UTC")
            .withUrlParam("forceConnectionTimeZoneToSession", "true")
            .also { container -> container.start() }
    }

    val kafka: KafkaContainer by lazy {
        KafkaContainer(Images.kafka).also { container ->
            if (System.getenv("COMMERCE_COUPON_LOAD_FIXED") == "1") {
                container.withEnv("KAFKA_HEAP_OPTS", "-Xms256m -Xmx512m")
            }
            constrainCouponLoad(container, 100_000, 1_024)
            container.start()
        }
    }

    val valkey: GenericContainer<*> by lazy {
        GenericContainer(Images.valkey)
            .withExposedPorts(VALKEY_PORT)
            .also { container ->
                constrainCouponLoad(container, 50_000, 256)
                container.start()
            }
    }

    // 한국어 형태소 분석(nori)이 필요한 시험이 많아 공식 이미지에 플러그인을 얹은 이미지를 한 번만 빌드해 씀
    val openSearch: GenericContainer<*> by lazy {
        val image = ImageFromDockerfile("commerce/opensearch-nori:${Images.versionOf(Images.openSearch)}", false)
            .withDockerfileFromBuilder { builder ->
                builder
                    .from(Images.openSearch)
                    .run("/usr/share/opensearch/bin/opensearch-plugin install --batch analysis-nori")
                    .build()
            }
        GenericContainer(image)
            .withEnv("discovery.type", "single-node")
            .withEnv("DISABLE_SECURITY_PLUGIN", "true")
            .withEnv("DISABLE_INSTALL_DEMO_CONFIG", "true")
            .withEnv("OPENSEARCH_JAVA_OPTS", OPENSEARCH_HEAP)
            .withEnv("cluster.routing.allocation.disk.threshold_enabled", "false")
            .withExposedPorts(OPENSEARCH_PORT)
            .waitingFor(
                Wait
                    .forHttp("/_cluster/health?wait_for_status=yellow&timeout=60s")
                    .forPort(OPENSEARCH_PORT)
                    .forStatusCode(200)
                    .withStartupTimeout(openSearchStartupTimeout),
            ).also { container -> container.start() }
    }

    val openSearchUrl: String
        get() {
            return "http://${openSearch.host}:${openSearch.getMappedPort(OPENSEARCH_PORT)}"
        }

    // 운영 Redis처럼 메모리 상한과 퇴출 정책을 건 Valkey가 필요한 모듈(랭킹·전시)이 쓰고, 시작은 부른 쪽이 함
    fun valkeyWithMemoryLimit(maxMemory: String, evictionPolicy: String): GenericContainer<*> {
        return GenericContainer(Images.valkey)
            .withExposedPorts(VALKEY_PORT)
            .withCommand("valkey-server", "--maxmemory", maxMemory, "--maxmemory-policy", evictionPolicy)
    }

    private fun constrainCouponLoad(container: GenericContainer<*>, cpuQuota: Long, memoryMib: Long) {
        if (System.getenv("COMMERCE_COUPON_LOAD_FIXED") != "1") {
            return
        }
        val memoryBytes = memoryMib * 1024 * 1024
        container.withCreateContainerCmdModifier { command ->
            checkNotNull(command.hostConfig)
                .withCpuPeriod(100_000L)
                .withCpuQuota(cpuQuota)
                .withMemory(memoryBytes)
                .withMemorySwap(memoryBytes)
        }
    }
}
