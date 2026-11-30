package com.commerce.coupon.firstcome.infra

import com.commerce.coupon.firstcome.infra.metrics.BacklogAgeMeterBinder
import com.commerce.support.Containers
import com.commerce.support.DataCleaner
import com.commerce.support.FlakyDataSource
import com.commerce.support.LogCapture
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.concurrent.thread

class BacklogAgeMeterBinderIT {
    private lateinit var couponDatabase: JdbcClient
    private lateinit var flakyDataSource: FlakyDataSource
    private lateinit var binder: BacklogAgeMeterBinder
    private lateinit var registry: SimpleMeterRegistry

    @BeforeEach
    fun bind() {
        val dataSource = DriverManagerDataSource(
            Containers.mysql.jdbcUrl,
            Containers.mysql.username,
            Containers.mysql.password,
        )
        couponDatabase = JdbcClient.create(dataSource)
        DataCleaner.clean(couponDatabase)
        TestClock.reset()
        flakyDataSource = FlakyDataSource(dataSource)
        binder = BacklogAgeMeterBinder(flakyDataSource, TestClock)
        registry = SimpleMeterRegistry()
        binder.bindTo(registry)
    }

    @Test
    fun `첫 조회 전에는 기동 시각부터 나이가 늘어난다`() {
        TestClock.advance(Duration.ofSeconds(100))

        age() shouldBe 100.0
    }

    @Test
    fun `빈 큐를 성공적으로 관측하면 나이는 0이다`() {
        TestClock.advance(Duration.ofSeconds(100))

        binder.refresh()

        age() shouldBe 0.0
    }

    @Test
    fun `접수만 되고 발급 결과가 없는 가장 오래된 응모의 나이를 낸다`() {
        insertEntry(userId = 1, status = "ACCEPTED", acceptedAt = ago(90))
        insertEntry(userId = 2, status = "ACCEPTED", acceptedAt = ago(30))
        insertEntry(userId = 3, status = "ISSUED", acceptedAt = ago(9_000))

        binder.refresh()

        age() shouldBe 90.0
    }

    @Test
    fun `접수 시각이 비어 있는 행은 가장 오래된 행의 나이를 가리지 않는다`() {
        insertEntry(userId = 1, status = "ACCEPTED", acceptedAt = null)
        insertEntry(userId = 2, status = "ACCEPTED", acceptedAt = ago(45))

        binder.refresh()

        age() shouldBe 45.0
    }

    @Test
    fun `쿼리가 실패하면 경고를 남기고 나이는 늘어나다가 다음 주기에 회복한다`() {
        binder.refresh()
        flakyDataSource.failing = true
        TestClock.advance(Duration.ofSeconds(60))

        LogCapture(BacklogAgeMeterBinder::class.java).use { logCapture ->
            binder.refresh()

            logCapture.warnings shouldContainExactly listOf(
                "backlog age refresh failed: pipeline=first-come, cause=java.sql.SQLException: database is down",
            )
        }
        age() shouldBe 60.0

        flakyDataSource.failing = false
        binder.refresh()

        age() shouldBe 0.0
    }

    @Test
    fun `시작하면 갱신 스레드가 하나 생기고 멈추면 사라진다`() {
        val threadCount = threadCount()

        binder.start()
        eventually { threadCount() shouldBe threadCount + 1 }
        binder.stop()

        eventually { threadCount() shouldBe threadCount }
    }

    @Test
    fun `읽기가 끝나지 않은 동안 다음 주기는 연결을 새로 열지 않고 건너뛴다`() {
        val release = flakyDataSource.hangNextConnection()
        val stuckRefresh = thread { binder.refresh() }
        eventually { flakyDataSource.connectionCount.get() shouldBe 1 }

        LogCapture(BacklogAgeMeterBinder::class.java).use { logCapture ->
            binder.refresh()

            logCapture.warnings shouldContainExactly listOf(
                "backlog age refresh failed: pipeline=first-come, " +
                    "cause=java.lang.IllegalStateException: previous read is still running",
            )
        }
        flakyDataSource.connectionCount.get() shouldBe 1

        release.countDown()
        stuckRefresh.join()
        binder.refresh()

        flakyDataSource.connectionCount.get() shouldBe 2
    }

    @Test
    fun `멈추면 끝나지 않은 읽기를 취소한다`() {
        flakyDataSource.hangNextConnection()

        binder.start()
        eventually { flakyDataSource.connectionCount.get() shouldBe 1 }
        binder.stop()

        eventually { flakyDataSource.interruptedWhileHanging.get() shouldBe 1 }
    }

    private fun age(): Double {
        return registry
            .get(BacklogAgeMeterBinder.METRIC_NAME)
            .tag("pipeline", BacklogAgeMeterBinder.PIPELINE)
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

    private fun insertEntry(userId: Long, status: String, acceptedAt: LocalDateTime?) {
        couponDatabase
            .sql(
                """
                INSERT INTO first_come_entries (template_id, user_id, status, accepted_at)
                VALUES (1, :userId, :status, :acceptedAt)
                """.trimIndent(),
            ).param("userId", userId)
            .param("status", status)
            .param("acceptedAt", acceptedAt)
            .update()
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun migrate() {
            Flyway
                .configure()
                .dataSource(Containers.mysql.jdbcUrl, Containers.mysql.username, Containers.mysql.password)
                .locations("classpath:db/migration")
                .load()
                .migrate()
        }
    }
}
