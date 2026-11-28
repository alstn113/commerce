package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import com.daon.commerce.display.viewing.domain.ViewingMetric
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

@Component
class ViewingStatistics(private val monotonicClockPort: MonotonicClockPort) {
    private val counters = ConcurrentHashMap<List<String>, LongAdder>()
    private val servedAges = ConcurrentHashMap<Long, ServedAge>()

    @Volatile private var clockOffsetMillis = 0L

    fun count(metric: ViewingMetric, vararg labels: String) {
        require(labels.size == metric.labelNames.size) { "${metric.metricName} labels: ${metric.labelNames}" }
        counters.computeIfAbsent(listOf(metric.name) + labels) { LongAdder() }.increment()
    }

    fun recordServedAge(exhibitionId: Long, age: Duration) {
        servedAges[exhibitionId] = ServedAge(age.toMillis(), monotonicClockPort.nanoTime())
    }

    fun clearServedAge(exhibitionId: Long) {
        servedAges.remove(exhibitionId)
    }

    fun maxServedAge(): Duration {
        val now = monotonicClockPort.nanoTime()
        servedAges.values.removeIf { served -> now - served.recordedAtNanos >= SERVED_AGE_WINDOW_NANOS }
        return Duration.ofMillis(servedAges.values.maxOfOrNull { served -> served.ageMillis } ?: 0L)
    }

    fun recordClockOffset(offset: Duration) {
        clockOffsetMillis = offset.toMillis()
    }

    fun clockOffset(): Duration {
        return Duration.ofMillis(clockOffsetMillis)
    }

    fun countOf(metric: ViewingMetric, vararg labels: String): Long {
        return counters[listOf(metric.name) + labels]?.sum() ?: 0L
    }

    private class ServedAge(val ageMillis: Long, val recordedAtNanos: Long)

    companion object {
        private val SERVED_AGE_WINDOW_NANOS = Duration.ofSeconds(30).toNanos()
    }
}
