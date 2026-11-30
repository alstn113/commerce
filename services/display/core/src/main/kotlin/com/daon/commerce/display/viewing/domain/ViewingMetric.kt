package com.daon.commerce.display.viewing.domain

enum class ViewingMetric(val metricName: String, val labelNames: List<String>) {
    EXHIBITION_RESPONSES("display.exhibition.responses", listOf("outcome")),
    CACHE_REQUESTS("display.cache.requests", listOf("layer", "result")),
    ORDER_LOOKUPS("display.order.lookups", listOf("result")),
    ASSEMBLIES("display.assembly", listOf("trigger", "result")),
}
