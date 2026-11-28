package com.daon.commerce.order.common.infra

import com.daon.commerce.order.common.infra.metrics.BacklogAgeMeterBinder
import com.daon.commerce.order.common.infra.metrics.BacklogPipeline
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.FlakyDataSource
import com.daon.commerce.system.support.LogCapture
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import javax.sql.DataSource
import kotlin.concurrent.thread

class BacklogAgeMeterBinderIT : AbstractIntegrationTest() {
    @Autowired lateinit var dataSource: DataSource

    private lateinit var flakyDataSource: FlakyDataSource
    private lateinit var binder: BacklogAgeMeterBinder
    private lateinit var registry: SimpleMeterRegistry

    @BeforeEach
    fun bind() {
        flakyDataSource = FlakyDataSource(dataSource)
        binder = BacklogAgeMeterBinder(flakyDataSource, TestClock)
        registry = SimpleMeterRegistry()
        binder.bindTo(registry)
    }

    @Test
    fun `첫 조회 전에는 기동 시각부터 나이가 늘어난다`() {
        TestClock.advance(Duration.ofSeconds(100))

        BacklogPipeline.entries.forEach { pipeline -> age(pipeline) shouldBe 100.0 }
    }

    @Test
    fun `빈 큐를 성공적으로 관측하면 나이는 0이다`() {
        TestClock.advance(Duration.ofSeconds(100))

        binder.refresh()

        listOf(
            BacklogPipeline.COUPON_COMMAND,
            BacklogPipeline.ORDER_EVENT,
            BacklogPipeline.PAYMENT_RECHECK,
        ).forEach { pipeline -> age(pipeline) shouldBe 0.0 }
        age(BacklogPipeline.RECONCILE) shouldBe 100.0
    }

    @Test
    fun `쿠폰 명령은 대기 중이거나 결과를 기다리는 가장 오래된 행의 나이를 낸다`() {
        insertOutbox(status = "PENDING", createdAt = ago(100))
        insertOutbox(status = "PENDING", createdAt = ago(40))
        insertOutbox(status = "SENDING", createdAt = ago(300))
        insertOutbox(status = "DONE", createdAt = ago(9_000))

        binder.refresh()

        age(BacklogPipeline.COUPON_COMMAND) shouldBe 300.0
    }

    @Test
    fun `주문 사건은 미발행 행의 나이를 낸다`() {
        insertOrderEvent(status = "PENDING", createdAt = ago(70))
        insertOrderEvent(status = "PUBLISHED", createdAt = ago(5_000))

        binder.refresh()

        age(BacklogPipeline.ORDER_EVENT) shouldBe 70.0
    }

    @Test
    fun `재조회 선점 지연은 결제 중과 결과 불명 시도의 updated_at에서 잰다`() {
        insertPaymentAttempt(id = "attempt-paying", status = "PAYING", updatedAt = ago(200))
        insertPaymentAttempt(id = "attempt-unknown", status = "UNKNOWN", updatedAt = ago(500))
        insertPaymentAttempt(id = "attempt-approved", status = "APPROVED", updatedAt = ago(9_000))

        binder.refresh()

        age(BacklogPipeline.PAYMENT_RECHECK) shouldBe 500.0
    }

    @Test
    fun `거래 대사는 완료된 회차의 window_to부터 나이를 잰다`() {
        insertReconciliationRun(kind = "TRANSACTION", windowTo = ago(900), finishedAt = ago(899))
        insertReconciliationRun(kind = "TRANSACTION", windowTo = ago(600), finishedAt = ago(599))
        insertReconciliationRun(kind = "TRANSACTION", windowTo = ago(10), finishedAt = null)
        insertReconciliationRun(kind = "SETTLEMENT", windowTo = ago(5), finishedAt = ago(4))

        binder.refresh()

        age(BacklogPipeline.RECONCILE) shouldBe 600.0
    }

    @Test
    fun `쿼리가 실패하면 경고를 남기고 나이는 늘어나다가 다음 주기에 회복한다`() {
        binder.refresh()
        flakyDataSource.failing = true
        TestClock.advance(Duration.ofSeconds(60))

        LogCapture(BacklogAgeMeterBinder::class.java).use { logCapture ->
            binder.refresh()

            logCapture.warnings.size shouldBe BacklogPipeline.entries.size
            logCapture.warnings shouldContainAll BacklogPipeline.entries.map { pipeline ->
                "backlog age refresh failed: pipeline=${pipeline.tag}, cause=java.sql.SQLException: database is down"
            }
        }
        age(BacklogPipeline.COUPON_COMMAND) shouldBe 60.0

        flakyDataSource.failing = false
        binder.refresh()

        age(BacklogPipeline.COUPON_COMMAND) shouldBe 0.0
    }

    @Test
    fun `한 파이프라인의 쿼리가 실패해도 다른 파이프라인은 갱신된다`() {
        orderDatabase.sql("RENAME TABLE reconciliation_runs TO reconciliation_runs_hidden").update()
        try {
            TestClock.advance(Duration.ofSeconds(60))

            binder.refresh()

            age(BacklogPipeline.COUPON_COMMAND) shouldBe 0.0
            age(BacklogPipeline.RECONCILE) shouldBe 60.0
        } finally {
            orderDatabase.sql("RENAME TABLE reconciliation_runs_hidden TO reconciliation_runs").update()
        }
    }

    @Test
    fun `scrape를 여러 번 불러도 DB 질의 수가 늘지 않는다`() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        binder.bindTo(prometheusRegistry)
        binder.refresh()
        val connectionCount = flakyDataSource.connectionCount.get()

        repeat(5) { prometheusRegistry.scrape() }

        flakyDataSource.connectionCount.get() shouldBe connectionCount
        prometheusRegistry.scrape() shouldContain "commerce_backlog_age_seconds{pipeline=\"coupon-command\"}"
    }

    @Test
    fun `시작하면 갱신 스레드가 하나 생기고 멈추면 사라진다`() {
        val threadCount = threadCount()

        binder.start()
        eventually { threadCount() shouldBe threadCount + 1 }
        binder.isRunning shouldBe true
        binder.stop()

        binder.isRunning shouldBe false
        eventually { threadCount() shouldBe threadCount }
    }

    @Test
    fun `읽기가 끝나지 않은 파이프라인은 다음 주기에 건너뛰고 나머지는 계속 읽는다`() {
        val release = flakyDataSource.hangNextConnection()
        val stuckRefresh = thread { binder.refresh() }
        eventually { flakyDataSource.connectionCount.get() shouldBe 1 }
        TestClock.advance(Duration.ofSeconds(60))

        LogCapture(BacklogAgeMeterBinder::class.java).use { logCapture ->
            binder.refresh()

            logCapture.warnings shouldBe listOf(
                "backlog age refresh failed: pipeline=${BacklogPipeline.COUPON_COMMAND.tag}, " +
                    "cause=java.lang.IllegalStateException: previous read is still running",
            )
        }
        age(BacklogPipeline.COUPON_COMMAND) shouldBe 60.0
        age(BacklogPipeline.ORDER_EVENT) shouldBe 0.0

        release.countDown()
        stuckRefresh.join()
        binder.refresh()

        age(BacklogPipeline.COUPON_COMMAND) shouldBe 0.0
    }

    @Test
    fun `멈추면 끝나지 않은 읽기를 취소한다`() {
        flakyDataSource.hangNextConnection()

        binder.start()
        eventually { flakyDataSource.connectionCount.get() shouldBe 1 }
        binder.stop()

        eventually { flakyDataSource.interruptedWhileHanging.get() shouldBe 1 }
    }

    private fun age(pipeline: BacklogPipeline): Double {
        return registry
            .get(BacklogAgeMeterBinder.METRIC_NAME)
            .tag("pipeline", pipeline.tag)
            .gauge()
            .value()
    }

    private fun threadCount(): Int {
        return Thread.getAllStackTraces().keys.count { thread ->
            thread.name == BacklogAgeMeterBinder.THREAD_NAME && thread.isAlive
        }
    }

    private fun ago(seconds: Long): LocalDateTime {
        return LocalDateTime.ofInstant(TestClock.instant().minusSeconds(seconds), ZoneOffset.UTC)
    }

    private fun insertOutbox(status: String, createdAt: LocalDateTime) {
        orderDatabase
            .sql(
                """
                INSERT INTO coupon_commands (order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (1, 'confirm', 'usage', '{}', :status, :createdAt, :createdAt)
                """.trimIndent(),
            ).param("status", status)
            .param("createdAt", createdAt)
            .update()
    }

    private fun insertOrderEvent(status: String, createdAt: LocalDateTime) {
        orderDatabase
            .sql(
                """
                INSERT INTO order_events (event_id, order_id, user_id, type, payload, status, next_attempt_at, created_at)
                VALUES (UUID(), 1, 1, 'ORDER_PAID', '{}', :status, :createdAt, :createdAt)
                """.trimIndent(),
            ).param("status", status)
            .param("createdAt", createdAt)
            .update()
    }

    private fun insertPaymentAttempt(id: String, status: String, updatedAt: LocalDateTime) {
        orderDatabase
            .sql(
                """
                INSERT INTO payment_attempts (id, order_id, status, created_at, updated_at)
                VALUES (:id, 1, :status, :updatedAt, :updatedAt)
                """.trimIndent(),
            ).param("id", id)
            .param("status", status)
            .param("updatedAt", updatedAt)
            .update()
    }

    private fun insertReconciliationRun(kind: String, windowTo: LocalDateTime, finishedAt: LocalDateTime?) {
        orderDatabase
            .sql(
                """
                INSERT INTO reconciliation_runs (kind, window_from, window_to, started_at, finished_at)
                VALUES (:kind, :windowTo, :windowTo, :windowTo, :finishedAt)
                """.trimIndent(),
            ).param("kind", kind)
            .param("windowTo", windowTo)
            .param("finishedAt", finishedAt)
            .update()
    }
}
