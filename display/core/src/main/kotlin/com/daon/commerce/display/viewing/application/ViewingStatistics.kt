package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.domain.ViewingMetric
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

@Component
class ViewingStatistics {
    private val counters = ConcurrentHashMap<List<String>, LongAdder>()
    private val servedAgesMillis = ConcurrentHashMap<Long, Long>()

    @Volatile private var clockOffsetMillis = 0L

    fun count(metric: ViewingMetric, vararg labels: String) {
        require(labels.size == metric.labelNames.size) { "${metric.metricName} labels: ${metric.labelNames}" }
        counters.computeIfAbsent(listOf(metric.name) + labels) { LongAdder() }.increment()
    }

    fun recordServedAge(exhibitionId: Long, age: Duration) {
        servedAgesMillis[exhibitionId] = age.toMillis()
    }

    fun clearServedAge(exhibitionId: Long) {
        servedAgesMillis.remove(exhibitionId)
    }

    fun maxServedAge(): Duration {
        return Duration.ofMillis(servedAgesMillis.values.maxOrNull() ?: 0L)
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

    fun entriesOf(metric: ViewingMetric): Map<List<String>, Long> {
        return counters
            .filterKeys { key -> key.first() == metric.name }
            .mapKeys { (key, _) -> key.drop(1) }
            .mapValues { (_, adder) -> adder.sum() }
    }
}
