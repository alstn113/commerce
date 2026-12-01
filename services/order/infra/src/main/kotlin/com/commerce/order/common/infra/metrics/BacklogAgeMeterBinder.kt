package com.commerce.order.common.infra.metrics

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
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Supplier
import javax.sql.DataSource

@Component
class BacklogAgeMeterBinder(private val dataSource: DataSource, private val clock: Clock) :
    MeterBinder,
    SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)
    private val oldestAt = clock.instant().let { startedAt ->
        BacklogPipeline.entries.associateWith { AtomicReference(startedAt) }
    }

    @Volatile
    private var refresher: ScheduledExecutorService? = null

    override fun bindTo(registry: MeterRegistry) {
        BacklogPipeline.entries.forEach { pipeline ->
            Gauge
                .builder(METRIC_NAME, Supplier { ageSeconds(pipeline) })
                .tag("pipeline", pipeline.tag)
                .baseUnit("seconds")
                .register(registry)
        }
    }

    override fun start() {
        refresher = Executors
            .newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, THREAD_NAME).also { thread -> thread.isDaemon = true }
            }.also { executor ->
                executor.scheduleWithFixedDelay({ refresh() }, 0, REFRESH_INTERVAL.toMillis(), TimeUnit.MILLISECONDS)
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
        for (pipeline in BacklogPipeline.entries) {
            try {
                val observedAt = clock.instant()
                val oldest = readOldest(pipeline, observedAt)
                val reference = oldestAt.getValue(pipeline)
                if (oldest != null) {
                    reference.set(oldest)
                } else if (pipeline.idleWhenEmpty) {
                    reference.set(observedAt)
                }
            } catch (exception: Exception) {
                log.warn(
                    "backlog age refresh failed: pipeline={}, cause={}",
                    pipeline.tag,
                    exception.javaClass.simpleName,
                )
            }
        }
    }

    private fun ageSeconds(pipeline: BacklogPipeline): Double {
        val oldest = oldestAt.getValue(pipeline).get()
        return Duration.between(oldest, clock.instant()).toMillis().coerceAtLeast(0) / MILLIS_PER_SECOND
    }

    private fun readOldest(pipeline: BacklogPipeline, observedAt: Instant): Instant? {
        return dataSource.connection.use { connection ->
            pipeline.queries.mapNotNull { query -> oldestOf(connection, query, observedAt) }.minOrNull()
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
        const val THREAD_NAME = "order-backlog-age"
        private val REFRESH_INTERVAL: Duration = Duration.ofSeconds(15)
        private const val QUERY_TIMEOUT_SECONDS = 5
        private const val MILLIS_PER_SECOND = 1000.0
    }
}
