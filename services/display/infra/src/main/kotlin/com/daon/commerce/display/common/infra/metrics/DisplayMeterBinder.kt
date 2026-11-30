package com.daon.commerce.display.common.infra.metrics

import com.daon.commerce.display.viewing.application.AssemblyLaneHandler
import com.daon.commerce.display.viewing.application.ViewingStatistics
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.display.viewing.domain.ViewingMetric
import io.micrometer.core.instrument.FunctionCounter
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.binder.MeterBinder
import org.springframework.stereotype.Component

@Component
class DisplayMeterBinder(
    private val viewingStatistics: ViewingStatistics,
    private val assemblyLaneHandler: AssemblyLaneHandler,
) : MeterBinder {
    override fun bindTo(registry: MeterRegistry) {
        bindCounters(registry, ViewingMetric.EXHIBITION_RESPONSES, RESPONSE_OUTCOMES.map { outcome -> listOf(outcome) })
        bindCounters(
            registry,
            ViewingMetric.CACHE_REQUESTS,
            CACHE_LAYERS.flatMap { layer -> CACHE_RESULTS.map { result -> listOf(layer, result) } },
        )
        bindCounters(registry, ViewingMetric.ORDER_LOOKUPS, ORDER_RESULTS.map { result -> listOf(result) })
        bindCounters(
            registry,
            ViewingMetric.ASSEMBLIES,
            AssemblyTrigger.entries.flatMap { trigger ->
                ASSEMBLY_RESULTS.map { result -> listOf(trigger.name.lowercase(), result) }
            },
        )
        Gauge
            .builder("display.value.age", viewingStatistics) { statistics ->
                statistics.maxServedAge().toMillis() /
                    MILLIS
            }
            .description("서빙 중인 카드의 최대 나이(초)")
            .baseUnit("seconds")
            .register(registry)
        Gauge
            .builder("display.clock.offset", viewingStatistics) { statistics ->
                statistics.clockOffset().toMillis() /
                    MILLIS
            }
            .description("인스턴스 시계 - DB NOW(6)(초). 왕복 지연 안에서 0에 가장 가까운 값")
            .baseUnit("seconds")
            .register(registry)
        Gauge
            .builder("display.assembly.queue", assemblyLaneHandler) { lane -> lane.queuedCount().toDouble() }
            .description("조립 대기열 길이")
            .register(registry)
    }

    private fun bindCounters(registry: MeterRegistry, metric: ViewingMetric, labelValues: List<List<String>>) {
        labelValues.forEach { values ->
            val builder = FunctionCounter.builder(metric.metricName, viewingStatistics) { statistics ->
                statistics.countOf(metric, *values.toTypedArray()).toDouble()
            }
            metric.labelNames.zip(values).forEach { (name, value) -> builder.tag(name, value) }
            builder.register(registry)
        }
    }

    companion object {
        private const val MILLIS = 1_000.0
        private val RESPONSE_OUTCOMES = listOf("served", "stale", "not_visible", "unavailable", "empty")
        private val CACHE_LAYERS = listOf("head", "value", "redis")
        private val CACHE_RESULTS = listOf("hit", "miss", "error")
        private val ORDER_RESULTS = listOf("ok", "busy", "timeout", "error", "circuit_open")
        private val ASSEMBLY_RESULTS = listOf("ok", "fail", "expired")
    }
}
