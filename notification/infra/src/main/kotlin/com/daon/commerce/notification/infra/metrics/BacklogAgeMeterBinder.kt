package com.daon.commerce.notification.infra.metrics

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.sql.Connection
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Supplier
import javax.sql.DataSource

@Component
class BacklogAgeMeterBinder(private val dataSource: DataSource, private val clock: Clock) :
    MeterBinder,
    SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)
    private val oldestAt = AtomicReference(clock.instant())
    private val reading = AtomicBoolean(false)

    @Volatile
    private var refresher: ScheduledExecutorService? = null

    override fun bindTo(registry: MeterRegistry) {
        Gauge
            .builder(METRIC_NAME, Supplier { ageSeconds() })
            .tag("pipeline", PIPELINE)
            .baseUnit("seconds")
            .register(registry)
    }

    override fun start() {
        refresher = Executors
            .newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, THREAD_NAME).also { thread -> thread.isDaemon = true }
            }.also { executor ->
                executor.scheduleWithFixedDelay(
                    { refresh() },
                    0,
                    REFRESH_INTERVAL.toMillis(),
                    TimeUnit.MILLISECONDS,
                )
            }
    }

    override fun stop() {
        refresher?.shutdownNow()
        refresher = null
    }

    override fun isRunning(): Boolean {
        return refresher != null
    }

    fun refresh() {
        try {
            val observedAt = clock.instant()
            oldestAt.set(readOldest(observedAt) ?: observedAt)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (exception: Exception) {
            log.warn("backlog age refresh failed: pipeline={}, cause={}", PIPELINE, exception.toString())
        }
    }

    private fun ageSeconds(): Double {
        return Duration.between(oldestAt.get(), clock.instant()).toMillis().coerceAtLeast(0) / MILLIS_PER_SECOND
    }

    private fun readOldest(observedAt: Instant): Instant? {
        check(reading.compareAndSet(false, true)) { "previous read is still running" }
        val task = FutureTask(
            Callable {
                try {
                    dataSource.connection.use { connection ->
                        QUERIES.mapNotNull { query -> oldestOf(connection, query, observedAt) }.minOrNull()
                    }
                } finally {
                    // 왜: 결과가 보이기 전에 풀어야 refresh()가 돌아온 직후의 다음 읽기가 건너뛰지 않음
                    reading.set(false)
                }
            },
        )
        Thread.startVirtualThread(task)
        try {
            return task.get(READ_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
        } catch (failure: ExecutionException) {
            throw failure.cause ?: failure
        } finally {
            task.cancel(true)
        }
    }

    private fun oldestOf(connection: Connection, query: String, observedAt: Instant): Instant? {
        return connection.prepareStatement(query).use { statement ->
            statement.queryTimeout = QUERY_TIMEOUT_SECONDS
            statement.executeQuery().use { resultSet ->
                if (resultSet.next()) {
                    resultSet.getTimestamp(1)?.toInstant() ?: observedAt
                } else {
                    null
                }
            }
        }
    }

    companion object {
        const val METRIC_NAME = "commerce.backlog.age"
        const val PIPELINE = "notification"
        const val THREAD_NAME = "notification-backlog-age"
        private val QUERIES = listOf(
            """
            SELECT COALESCE(notification.occurred_at, inbox.occurred_at)
            FROM notifications notification FORCE INDEX (idx_notifications_status_id)
            LEFT JOIN inbox ON inbox.event_id = notification.event_id
            WHERE notification.status = 'PENDING'
            ORDER BY notification.id LIMIT 1
            """.trimIndent(),
            """
            SELECT COALESCE(notification.occurred_at, inbox.occurred_at)
            FROM notifications notification FORCE INDEX (idx_notifications_status_id)
            LEFT JOIN inbox ON inbox.event_id = notification.event_id
            WHERE notification.status = 'SENDING'
            ORDER BY notification.id LIMIT 1
            """.trimIndent(),
        )
        private val REFRESH_INTERVAL: Duration = Duration.ofSeconds(15)
        private val READ_TIMEOUT: Duration = Duration.ofSeconds(10)
        private const val QUERY_TIMEOUT_SECONDS = 5
        private const val MILLIS_PER_SECOND = 1000.0
    }
}
