package com.commerce.order.common.infra

import com.commerce.order.OrderIntegrationTest
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.string.shouldContain
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class MetricNamesIT : OrderIntegrationTest() {
    @Autowired lateinit var prometheusMeterRegistry: PrometheusMeterRegistry

    @Test
    fun `요청 지연은 경계 네 개와 무한대 버킷으로만 나온다`() {
        orderApi.asUser(1).get("/api/v1/cart")

        val scraped = prometheusMeterRegistry.scrape()

        scraped shouldContain "http_server_requests_seconds_bucket{"
        scraped shouldContain "http_server_requests_seconds_count{"
        val bounds = Regex("""http_server_requests_seconds_bucket\{[^}]*le="([^"]+)"""")
            .findAll(scraped)
            .map { match -> match.groupValues[1] }
            .toList()
        bounds.distinct() shouldContainExactlyInAnyOrder listOf("0.1", "0.5", "1.0", "3.0", "+Inf")
    }

    @Test
    fun `알림과 진단에 쓰는 지표 이름이 나온다`() {
        val scraped = prometheusMeterRegistry.scrape()

        listOf(
            "hikaricp_connections_pending{",
            "hikaricp_connections_active{",
            "hikaricp_connections_max{",
            "hikaricp_connections_timeout_total{",
            "resilience4j_circuitbreaker_state{",
            "resilience4j_circuitbreaker_calls_seconds_count{",
            "resilience4j_circuitbreaker_not_permitted_calls_total{",
            "kafka_consumer_fetch_manager_records_lag_max{",
            "spring_kafka_listener_seconds_count{",
            "logback_events_total{level=\"error\"}",
            "process_start_time_seconds ",
            "commerce_backlog_age_seconds{pipeline=\"coupon-command\"}",
            "commerce_backlog_age_seconds{pipeline=\"order-event\"}",
            "commerce_backlog_age_seconds{pipeline=\"payment-recheck\"}",
            "commerce_backlog_age_seconds{pipeline=\"reconcile\"}",
        ).forEach { name -> scraped shouldContain name }
    }

    @Test
    fun `토큰 없는 요청의 401은 uri가 UNKNOWN으로 기록된다`() {
        orderApi.get("/api/v1/cart")

        prometheusMeterRegistry.scrape() shouldContain
            """http_server_requests_seconds_count{error="none",exception="none",method="GET",outcome="CLIENT_ERROR",status="401",uri="UNKNOWN"}"""
    }
}
