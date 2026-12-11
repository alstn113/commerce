package com.commerce.coupon.firstcome.application

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.firstcome.presentation.consumer.FirstComeIssueListener
import com.commerce.support.Containers
import com.commerce.support.Http
import com.commerce.support.KafkaSupport
import com.commerce.support.TestJwt
import com.commerce.support.eventually
import com.commerce.support.valkeyCli
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.MeterRegistry
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import
import org.springframework.kafka.listener.MessageListenerContainer
import org.testcontainers.containers.BindMode
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy
import org.testcontainers.utility.DockerImageName
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeText

@Import(FirstComeLoadController::class)
@EnabledIfEnvironmentVariable(named = "COMMERCE_COUPON_EXTERNAL_HOST_ROOT", matches = ".+")
class FirstComeThreeWayLoadIT : CouponIntegrationTest() {
    @Autowired lateinit var meters: MeterRegistry

    @Test
    fun `한 행사에서 요청 응답과 DB 발급 관측 시간을 기록합니다`() {
        val hostRoot = checkNotNull(System.getenv("COMMERCE_COUPON_EXTERNAL_HOST_ROOT"))
        val output = Path.of(checkNotNull(System.getenv("COMMERCE_COUPON_LOAD"))).createDirectories()
        val relativeOutput = Path.of("/workspace").relativize(output)
        val mode = checkNotNull(System.getenv("COMMERCE_COUPON_MODE"))
        require(mode in setOf("direct", "single", "batch"))
        val batch = environment.getProperty("coupon.first-come-batch.enabled", Boolean::class.java, false)
        check(batch == (mode == "batch"))
        val overlap = System.getenv("COMMERCE_COUPON_WORKER_OVERLAP").orEmpty()
        require(overlap.isEmpty() || (mode == "batch" && overlap in setOf("active", "paused")))
        warmup(mode)
        val issuer = admissionIssuer(overlap)
        val templateId = template(name = "comparison", maxIssue = CAPACITY, firstCome = true)
        val driver = loadDriver(hostRoot, relativeOutput, mode, templateId)

        output.resolve("experiment.txt").writeText("mode=$mode rate=$RATE seconds=$SECONDS capacity=$CAPACITY\n")
        val tokenFile = output.resolve("tokens.txt")
        tokenFile.writeText((1..RATE * SECONDS).joinToString("\n") { user -> TestJwt.token(user.toLong()) })
        try {
            observeIssuance(output, mode, templateId) {
                runDriver(output, templateId, driver, overlap, issuer)
            }
        } finally {
            tokenFile.deleteIfExists()
            driver.stop()
        }
    }

    private fun admissionIssuer(overlap: String): MessageListenerContainer? {
        if (overlap.isEmpty()) {
            return null
        }
        val group = FirstComeIssueListener.ISSUE_REQUESTS_GROUP
        val topic = FirstComeIssueListener.ISSUE_REQUESTS_TOPIC
        eventually { KafkaSupport.consumerLag(group, topic) shouldBe 0L }
        return kafkaListenerEndpointRegistry.listenerContainers.single { it.groupId == group }
    }

    private fun runDriver(
        output: Path,
        templateId: Long,
        driver: GenericContainer<Nothing>,
        overlap: String,
        issuer: MessageListenerContainer?,
    ) {
        val pausedIssuer = issuer?.takeIf { overlap == "paused" }
        try {
            if (pausedIssuer != null) {
                pausedIssuer.pause()
                eventually { pausedIssuer.isContainerPaused shouldBe true }
            }
            driver.start()
            if (issuer != null) {
                val issuedAtEndOfResponses = issued(templateId)
                output.resolve("worker-overlap.txt").writeText(
                    "overlap=$overlap issued_at_end_of_responses=$issuedAtEndOfResponses\n",
                )
                if (pausedIssuer != null) {
                    issuedAtEndOfResponses shouldBe 0
                }
            }
        } finally {
            pausedIssuer?.resume()
        }
    }

    private fun observeIssuance(
        output: Path,
        mode: String,
        templateId: Long,
        drive: () -> Unit,
    ) {
        val mysql = Containers.mysql
        DriverManager.getConnection(mysql.jdbcUrl, mysql.username, mysql.password).use { connection ->
            connection.prepareStatement("SELECT user_id FROM user_coupons WHERE template_id = ?").use { statement ->
                statement.setLong(1, templateId)
                snapshot(output, "before")
                collectObservations(output, statement, drive) { seen, sampler ->
                    awaitObservations(output, seen, sampler)
                    verifyResults(output, mode, templateId)
                }
            }
        }
    }

    private fun collectObservations(
        output: Path,
        statement: PreparedStatement,
        drive: () -> Unit,
        finishRound: (ConcurrentHashMap<Long, Long>, ScheduledFuture<*>) -> Unit,
    ) {
        val seen = ConcurrentHashMap<Long, Long>()
        val executor = Executors.newSingleThreadScheduledExecutor()
        val sampler = executor.scheduleWithFixedDelay(
            { observeCoupons(statement, seen) },
            0,
            POLL_MILLIS,
            TimeUnit.MILLISECONDS,
        )
        try {
            drive()
            finishRound(seen, sampler)
        } finally {
            sampler.cancel(false)
            executor.shutdown()
            check(executor.awaitTermination(20, TimeUnit.SECONDS))
            output.resolve("db-observed.csv").writeText(
                seen.toSortedMap().entries.joinToString(
                    "\n",
                    prefix = "user,db_seen_unix_ms\n",
                    postfix = "\n",
                ) { (user, observedAt) ->
                    "$user,$observedAt"
                },
            )
            snapshot(output, "after")
        }
    }

    private fun observeCoupons(statement: PreparedStatement, seen: ConcurrentHashMap<Long, Long>) {
        if (seen.size >= RATE * SECONDS) {
            return
        }
        statement.executeQuery().use { rows ->
            val observedAt = System.currentTimeMillis()
            while (rows.next()) {
                seen.putIfAbsent(rows.getLong(1), observedAt)
            }
        }
    }

    private fun awaitObservations(output: Path, seen: ConcurrentHashMap<Long, Long>, sampler: ScheduledFuture<*>) {
        val requests = output
            .resolve("requests.csv")
            .toFile()
            .readLines()
            .drop(1)
        requests.size shouldBe RATE * SECONDS
        val lastSentAt = requests.maxOf { it.split(',')[1].toLong() }
        val cutoff = lastSentAt + 90_000
        val timeRemaining = (cutoff - System.currentTimeMillis()).coerceAtLeast(0)
        eventually(timeoutMillis = timeRemaining + POLL_MILLIS, pollIntervalMillis = POLL_MILLIS) {
            if (sampler.isDone) {
                sampler.get()
            }
            if (System.currentTimeMillis() < cutoff) {
                seen.size shouldBe requests.size
            }
        }
    }

    private fun warmup(mode: String) {
        val warmup = template(name = "warmup", maxIssue = 20, firstCome = true)
        val http = Http { couponUrl }
        for (user in 1L..20L) {
            eventually(timeoutMillis = 15_000) {
                if (mode == "direct") {
                    http.asUser(user).post("/api/v1/coupon-templates/$warmup/entries/direct").status shouldBe 200
                } else {
                    val response = enter(warmup, user)
                    withClue("준비 요청 오류 코드 ${response.map["code"]}") { response.status shouldBe 202 }
                }
            }
        }
        eventually { issued(warmup) shouldBe 20 }
    }

    private fun loadDriver(
        hostRoot: String,
        relativeOutput: Path,
        mode: String,
        templateId: Long,
    ): GenericContainer<Nothing> {
        val path = "/api/v1/coupon-templates/$templateId/entries"
        return GenericContainer<Nothing>(DockerImageName.parse(DRIVER_IMAGE)).apply {
            withNetworkMode("container:commerce-coupon-bench-fixed")
            withFileSystemBind("$hostRoot/$relativeOutput", "/run-input", BindMode.READ_WRITE)
            withFileSystemBind("$hostRoot/tests/load/out/three-way-driver", "/load-driver", BindMode.READ_ONLY)
            withEnv("RATE", RATE.toString())
            withEnv("GOMAXPROCS", "2")
            withEnv("ENTRY_URL", "$couponUrl$path" + if (mode == "direct") "/direct" else "")
            withCreateContainerCmdModifier { command ->
                command.withUser("0:0")
                command.withEntrypoint("/load-driver")
                checkNotNull(command.hostConfig).withNanoCPUs(2_000_000_000L).withMemory(768L * 1024 * 1024)
            }
            withStartupCheckStrategy(OneShotStartupCheckStrategy().withTimeout(Duration.ofSeconds(80)))
            withCommand("run")
        }
    }

    private fun verifyResults(output: Path, mode: String, templateId: Long) {
        val issued = issued(templateId)
        val recorded = couponDatabase
            .sql("SELECT COUNT(*) FROM first_come_issue_results WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single()
        val counter = couponDatabase
            .sql("SELECT issued_count FROM coupon_issuance_counters WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single()
        val distinct = couponDatabase
            .sql("SELECT COUNT(DISTINCT user_id) FROM user_coupons WHERE template_id = ?")
            .param(templateId)
            .query(Int::class.java)
            .single()
        output.resolve("result.txt").writeText(
            "mode=$mode template=$templateId issued=$issued decisions=$recorded counter=$counter distinct=$distinct\n",
        )
        recorded shouldBe issued
        counter shouldBe issued
        distinct shouldBe issued
        check(issued <= CAPACITY)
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
        const val RATE = 900
        const val SECONDS = 8
        const val CAPACITY = 7_300
        const val POLL_MILLIS = 100L
        const val DRIVER_IMAGE = "grafana/k6@sha256:2dd4756ec6e14e62778916e1eb850108e4b499304c02df56760fa0bdb0fba0b8"
    }
}
