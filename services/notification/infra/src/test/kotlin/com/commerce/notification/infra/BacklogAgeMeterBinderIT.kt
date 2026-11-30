package com.commerce.notification.infra

import com.commerce.notification.infra.metrics.BacklogAgeMeterBinder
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
    private lateinit var notificationDatabase: JdbcClient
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
        notificationDatabase = JdbcClient.create(dataSource)
        DataCleaner.clean(notificationDatabase)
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
    fun `보내지 못했거나 보내는 중인 가장 오래된 알림의 사건 시각에서 나이를 잰다`() {
        insertNotification(eventId = "event-1", status = "PENDING", occurredAt = ago(50))
        insertNotification(eventId = "event-2", status = "SENDING", occurredAt = ago(20))
        insertNotification(eventId = "event-3", status = "SENT", occurredAt = ago(9_000))

        binder.refresh()

        age() shouldBe 50.0
    }

    @Test
    fun `알림의 사건 시각이 비어 있으면 받은 사건함의 시각으로 대체한다`() {
        insertInbox(eventId = "event-1", occurredAt = ago(80))
        insertNotification(eventId = "event-1", status = "PENDING", occurredAt = null)

        binder.refresh()

        age() shouldBe 80.0
    }

    @Test
    fun `두 시각이 모두 없으면 관측 시각으로 두어 나이는 0이다`() {
        TestClock.advance(Duration.ofSeconds(100))
        insertNotification(eventId = "event-1", status = "PENDING", occurredAt = null)

        binder.refresh()

        age() shouldBe 0.0
    }

    @Test
    fun `쿼리가 실패하면 경고를 남기고 나이는 늘어나다가 다음 주기에 회복한다`() {
        binder.refresh()
        flakyDataSource.failing = true
        TestClock.advance(Duration.ofSeconds(60))

        LogCapture(BacklogAgeMeterBinder::class.java).use { logCapture ->
            binder.refresh()

            logCapture.warnings shouldContainExactly listOf(
                "backlog age refresh failed: pipeline=notification, cause=java.sql.SQLException: database is down",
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
                "backlog age refresh failed: pipeline=notification, " +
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

    private fun insertNotification(eventId: String, status: String, occurredAt: LocalDateTime?) {
        notificationDatabase
            .sql(
                """
                INSERT INTO notifications
                    (event_id, user_id, order_id, type, message, status, next_attempt_at, occurred_at)
                VALUES (:eventId, 1, 1, 'ORDER_PAID', 'message', :status, :now, :occurredAt)
                """.trimIndent(),
            ).param("eventId", eventId)
            .param("status", status)
            .param("now", ago(0))
            .param("occurredAt", occurredAt)
            .update()
    }

    private fun insertInbox(eventId: String, occurredAt: LocalDateTime) {
        notificationDatabase
            .sql(
                """
                INSERT INTO inbox (event_id, order_id, type, occurred_at, received_at)
                VALUES (:eventId, 1, 'ORDER_PAID', :occurredAt, :occurredAt)
                """.trimIndent(),
            ).param("eventId", eventId)
            .param("occurredAt", occurredAt)
            .update()
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun migrate() {
            Flyway
                .configure()
                .dataSource(Containers.mysql.jdbcUrl, Containers.mysql.username, Containers.mysql.password)
                .locations("classpath:db/notification")
                .load()
                .migrate()
        }
    }
}
