package com.daon.commerce.display.viewing.infra

import com.daon.commerce.display.viewing.application.ViewingStatistics
import com.daon.commerce.display.viewing.domain.ViewingMetric
import com.daon.commerce.system.support.AbstractDisplayTest
import com.daon.commerce.system.support.SectionFixture
import io.kotest.matchers.string.shouldContain
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.junit.jupiter.api.Test

class DisplayMetricNamesIT : AbstractDisplayTest() {
    private val prometheusMeterRegistry by lazy { bean(PrometheusMeterRegistry::class.java) }

    @Test
    fun `응답·캐시·order·조립 지표가 라벨과 함께 나오고 요청 뒤 값이 오른다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))))
        val statistics = bean(ViewingStatistics::class.java)
        val servedBefore = statistics.countOf(ViewingMetric.EXHIBITION_RESPONSES, "served")
        val lookupsBefore = statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "ok")
        displayApi.get("/display/exhibitions/$id").status
        displayApi.get("/display/exhibitions/$MISSING_ID").status

        val scraped = prometheusMeterRegistry.scrape()

        listOf(
            """display_exhibition_responses_total{outcome="served"}""",
            """display_exhibition_responses_total{outcome="not_visible"}""",
            """display_exhibition_responses_total{outcome="unavailable"}""",
            """display_cache_requests_total{layer="head",result="hit"}""",
            """display_cache_requests_total{layer="value",result="miss"}""",
            """display_cache_requests_total{layer="redis",result="miss"}""",
            """display_order_lookups_total{result="ok"}""",
            """display_order_lookups_total{result="circuit_open"}""",
            """display_assembly_total{result="ok",trigger="cold"}""",
            "display_head_read_seconds_bucket{",
            "display_value_age_seconds ",
            "display_clock_offset_seconds ",
            "display_assembly_queue ",
        ).forEach { name -> scraped shouldContain name }
        scraped shouldContain """display_exhibition_responses_total{outcome="served"} ${servedBefore + 1}.0"""
        scraped shouldContain """display_order_lookups_total{result="ok"} ${lookupsBefore + 1}.0"""
    }

    companion object {
        private const val MISSING_ID = 99_999L
    }
}
