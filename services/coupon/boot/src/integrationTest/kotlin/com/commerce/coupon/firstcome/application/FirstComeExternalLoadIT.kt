package com.commerce.coupon.firstcome.application

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.firstcome.presentation.consumer.FirstComeIssueListener
import com.commerce.support.Containers
import com.commerce.support.KafkaSupport
import com.commerce.support.TestJwt
import com.commerce.support.eventually
import com.commerce.support.valkeyCli
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.MeterRegistry
import org.apache.kafka.common.utils.Utils
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.testcontainers.containers.BindMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy
import org.testcontainers.utility.DockerImageName
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.lang.management.ManagementFactory
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readText
import kotlin.io.path.writeText

@EnabledIfEnvironmentVariable(named = "COMMERCE_COUPON_EXTERNAL_HOST_ROOT", matches = ".+")
class FirstComeExternalLoadIT : CouponIntegrationTest() {
    @Autowired lateinit var meters: MeterRegistry

    @Test
    fun `별도 부하 생성기에서 행사 접수와 발급 완료를 측정합니다`() {
        val hostRoot = checkNotNull(System.getenv("COMMERCE_COUPON_EXTERNAL_HOST_ROOT"))
        val output = Path.of(checkNotNull(System.getenv("COMMERCE_COUPON_LOAD"))).createDirectories()
        val relativeOutput = Path.of("/workspace").relativize(output)
        val seconds = checkNotNull(System.getenv("COMMERCE_COUPON_LOAD_SECONDS")).toInt()
        val rate = checkNotNull(System.getenv("COMMERCE_COUPON_LOAD_RATES")).toInt()
        val batch = environment.getProperty("coupon.first-come-batch.enabled", Boolean::class.java, false)
        val size = System.getenv("COUPON_FIRST_COME_BATCH_SIZE") ?: "50"
        output.resolve("experiment.txt").writeText("batch=$batch size=$size targetRate=$rate seconds=$seconds\n")
        val templateCount = System.getenv("COMMERCE_COUPON_EXTERNAL_EVENTS")?.toInt() ?: 1
        warmup()
        val templates = templatesOnDistinctPartitions(templateCount, rate * seconds + 100)
        val driver = loadDriver(hostRoot, relativeOutput, rate, seconds, templates)
        val tokenFile = output.resolve("tokens.txt")
        tokenFile.writeText((1..rate * seconds).joinToString("\n") { user -> TestJwt.token(user.toLong()) })
        val samples = ConcurrentLinkedQueue<String>()
        val start = System.nanoTime()
        output.resolve("sampler-start-unix-ms.txt").writeText(
            java.time.Instant
                .now()
                .toEpochMilli()
                .toString(),
        )
        val sampler = Executors.newSingleThreadScheduledExecutor()
        val task = sampler.scheduleWithFixedDelay(
            {
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                val decided = templates.sumOf(::issued)
                val pending = meters.find("hikaricp.connections.pending").gauge()?.value()
                val threads = ManagementFactory.getThreadMXBean()
                val blocked = threads.getThreadInfo(threads.allThreadIds).count {
                    it?.threadState ==
                        Thread.State.BLOCKED
                }
                samples.add("$elapsedMs,$decided,$pending,$blocked")
            },
            0,
            1,
            TimeUnit.SECONDS,
        )
        try {
            snapshot(output, "before")
            driver.start()
            verifyResults(output, templates)
        } finally {
            task.cancel(false)
            sampler.shutdown()
            sampler.awaitTermination(3, TimeUnit.SECONDS)
            output.resolve("progress.csv").writeText(
                (
                    listOf("sinceSamplerMs,dbIssued,jdbcPending,jvmBlockedThreads") +
                        samples
                    ).joinToString("\n", postfix = "\n"),
            )
            snapshot(output, "after")
            tokenFile.deleteIfExists()
            driver.stop()
        }
    }

    private fun warmup() {
        val warmup = template(name = "warmup", maxIssue = 20, firstCome = true)
        for (user in 1L..20L) {
            eventually(timeoutMillis = 15_000) {
                val response = enter(warmup, user)
                withClue("준비 요청 오류 코드 ${response.map["code"]}") { response.status shouldBe 202 }
            }
        }
        eventually { issued(warmup) shouldBe 20 }
    }

    private fun loadDriver(
        hostRoot: String,
        relativeOutput: Path,
        rate: Int,
        seconds: Int,
        templates: List<Long>,
    ): GenericContainer<Nothing> {
        return GenericContainer<Nothing>(DockerImageName.parse(K6_IMAGE)).apply {
            withNetworkMode("container:commerce-coupon-bench-fixed")
            withFileSystemBind("$hostRoot/$relativeOutput", "/run-input", BindMode.READ_WRITE)
            withFileSystemBind("$hostRoot/tests/load/checks/first-come-external.js", "/spec.js", BindMode.READ_ONLY)
            withEnv("RATE", rate.toString())
            withEnv("DURATION_SECONDS", seconds.toString())
            withEnv("ENTRY_URL", templates.joinToString(",") { "$couponUrl/api/v1/coupon-templates/$it/entries" })
            withCreateContainerCmdModifier { command ->
                command.withUser("0:0")
                checkNotNull(command.hostConfig).withNanoCPUs(2_000_000_000L).withMemory(768L * 1024 * 1024)
            }
            withStartupCheckStrategy(OneShotStartupCheckStrategy().withTimeout(Duration.ofSeconds(160)))
            withCommand("run", "--quiet", "/spec.js")
        }
    }

    private fun verifyResults(output: Path, templates: List<Long>) {
        val json = jacksonObjectMapper().readTree(output.resolve("k6-summary.json").readText())
        val accepted = json
            .path("metrics")
            .path("accepted")
            .path("values")
            .path("count")
            .asInt()
        check(accepted > 0) { "성공한 접수 요청이 없습니다." }
        eventually(timeoutMillis = 90_000, pollIntervalMillis = 500) {
            templates.sumOf(::issued) shouldBe accepted
        }
        eventually {
            KafkaSupport.consumerLag(
                FirstComeIssueListener.ISSUE_REQUESTS_GROUP,
                FirstComeIssueListener.ISSUE_REQUESTS_TOPIC,
            ) shouldBe
                0L
        }
        val issued = templates.sumOf(::issued)
        val recorded = templates.sumOf { template ->
            couponDatabase
                .sql("SELECT COUNT(*) FROM first_come_issue_results WHERE template_id = ?")
                .param(template)
                .query(Int::class.java)
                .single()
        }
        val counter = templates.sumOf { template ->
            couponDatabase
                .sql("SELECT issued_count FROM coupon_issuance_counters WHERE template_id = ?")
                .param(template)
                .query(Int::class.java)
                .single()
        }
        recorded shouldBe accepted
        counter shouldBe issued
        output.resolve("result.txt").writeText(
            "templates=$templates accepted=$accepted issued=$issued decisions=$recorded counter=$counter kafkaLag=0\n",
        )
    }

    private fun templatesOnDistinctPartitions(count: Int, capacity: Int): List<Long> {
        require(count in 1..ISSUE_PARTITIONS)
        val byPartition = linkedMapOf<Int, Long>()
        for (index in 1..30) {
            val id = template(name = "fixture-$index", maxIssue = capacity, firstCome = true)
            val partition = Utils.toPositive(Utils.murmur2(id.toString().toByteArray())) % ISSUE_PARTITIONS
            byPartition.putIfAbsent(partition, id)
            if (byPartition.size == count) {
                return byPartition.values.toList()
            }
        }
        error("서로 다른 Kafka 파티션을 쓰는 행사 $count 건을 만들지 못했습니다.")
    }

    private fun issued(templateId: Long): Int {
        return couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single()
    }

    private fun snapshot(output: Path, phase: String) {
        val metersText = meters.meters
            .filter { meter ->
                val name = meter.id.name
                name.startsWith("hikaricp.connections") ||
                    name.startsWith("spring.kafka.listener") ||
                    name.startsWith("tomcat.threads") ||
                    name.startsWith("commerce.experiment.firstcome") ||
                    name == "process.cpu.usage"
            }.joinToString("\n") { meter ->
                val distribution = (meter as? io.micrometer.core.instrument.Timer)
                    ?.takeSnapshot()
                    ?.percentileValues()
                    ?.joinToString()
                "${meter.id} ${meter.measure().joinToString {
                    "${it.statistic}=${it.value}"
                }} ${distribution.orEmpty()}"
            }
        output.resolve("meters-$phase.txt").writeText(metersText)
        output.resolve("valkey-$phase.txt").writeText(Containers.valkey.valkeyCli("INFO", "all"))
        val sql = couponDatabase
            .sql(
                """
                SELECT EVENT_NAME, COUNT_STAR, SUM_TIMER_WAIT
                FROM performance_schema.events_statements_summary_global_by_event_name
                WHERE EVENT_NAME IN ('statement/sql/insert', 'statement/sql/update', 'statement/sql/commit', 'statement/sql/select')
                ORDER BY EVENT_NAME
                """.trimIndent(),
            ).query { row, _ -> (1..3).joinToString(",") { column -> row.getString(column) } }
            .list()
        output
            .resolve(
                "mysql-$phase.csv",
            ).writeText((listOf("event,count,sumPicoseconds") + sql).joinToString("\n", postfix = "\n"))
        val disk = couponDatabase
            .sql(
                """
                SELECT EVENT_NAME, COUNT_WRITE, SUM_TIMER_WRITE
                FROM performance_schema.file_summary_by_event_name
                WHERE EVENT_NAME LIKE 'wait/io/file/innodb/%'
                ORDER BY EVENT_NAME
                """.trimIndent(),
            ).query { row, _ -> (1..3).joinToString(",") { column -> row.getString(column) } }
            .list()
        output
            .resolve(
                "mysql-disk-$phase.csv",
            ).writeText((listOf("event,writes,writePicoseconds") + disk).joinToString("\n", postfix = "\n"))
    }

    private companion object {
        const val ISSUE_PARTITIONS = 3
        const val K6_IMAGE = "grafana/k6@sha256:2dd4756ec6e14e62778916e1eb850108e4b499304c02df56760fa0bdb0fba0b8"
    }
}
