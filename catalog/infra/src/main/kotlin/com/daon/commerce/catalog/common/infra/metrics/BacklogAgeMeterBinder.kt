package com.daon.commerce.catalog.common.infra.metrics

import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import org.slf4j.LoggerFactory
import org.springframework.context.SmartLifecycle
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Supplier

abstract class BacklogAgeMeterBinder(
    private val clock: Clock,
    private val pipeline: String,
    private val threadName: String,
) : MeterBinder,
    SmartLifecycle {
    private val log = LoggerFactory.getLogger(javaClass)
    private val sinceAt = AtomicReference(clock.instant())

    @Volatile
    private var refresher: ScheduledExecutorService? = null

    protected abstract fun readLastObservedAt(): Instant?

    override fun bindTo(registry: MeterRegistry) {
        Gauge
            .builder(METRIC_NAME, Supplier { ageSeconds() })
            .tag("pipeline", pipeline)
            .baseUnit("seconds")
            .register(registry)
    }

    override fun start() {
        refresher = Executors
            .newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, threadName).also { thread -> thread.isDaemon = true }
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
            val lastObservedAt = readLastObservedAt()
            if (lastObservedAt != null) {
                sinceAt.set(lastObservedAt)
            }
        } catch (exception: Exception) {
            log.warn("backlog age refresh failed: pipeline={}, cause={}", pipeline, exception.toString())
        }
    }

    private fun ageSeconds(): Double {
        return Duration.between(sinceAt.get(), clock.instant()).toMillis().coerceAtLeast(0) / MILLIS_PER_SECOND
    }

    companion object {
        const val METRIC_NAME = "commerce.backlog.age"
        private val REFRESH_INTERVAL: Duration = Duration.ofSeconds(15)
        private const val MILLIS_PER_SECOND = 1000.0
    }
}
