package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.domain.ViewingMetric
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

@Component
class ViewingStatistics {
    private val counters = ConcurrentHashMap<List<String>, LongAdder>()

    fun count(metric: ViewingMetric, vararg labels: String) {
        require(labels.size == metric.labelNames.size) { "${metric.metricName} labels: ${metric.labelNames}" }
        counters.computeIfAbsent(listOf(metric.name) + labels) { LongAdder() }.increment()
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
