package com.daon.commerce.display.viewing.infra.order

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import com.daon.commerce.display.viewing.application.ViewingStatistics
import com.daon.commerce.display.viewing.application.exception.ProductSourceUnavailableException
import com.daon.commerce.display.viewing.domain.ViewingMetric
import com.daon.commerce.display.viewing.infra.order.config.OrderDisplayProperties
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class OrderDisplayProductAdapterTest :
    DescribeSpec({
        val order = StubOrderServer()
        val statistics = ViewingStatistics(
            object : MonotonicClockPort {
                override fun nanoTime(): Long {
                    return System.nanoTime()
                }
            },
        )
        val registry = CircuitBreakerRegistry.of(
            CircuitBreakerConfig
                .custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .recordExceptions(OrderDisplayCallException::class.java)
                .build(),
        )
        val adapter = OrderDisplayProductAdapter(
            orderDisplayClient = OrderDisplayClient(
                OrderDisplayProperties(baseUrl = order.url, serviceToken = "token-1"),
            ),
            circuitBreakerRegistry = registry,
            viewingStatistics = statistics,
        )

        afterSpec { order.close() }

        describe("order 어댑터") {
            it("성공은 ok로 세고 실패는 종류별로 세며 연속 실패하면 서킷이 열려 보내지 않는다") {
                order.body =
                    """{"items":[{"productId":1,"name":"a","price":1,"status":"ON_SALE","purchasable":true}]}"""
                adapter.lookup(listOf(1)).single().productId shouldBe 1

                order.status = 503
                order.body = """{"code":"PRODUCT_READ_BUSY"}"""
                repeat(FAILURES) {
                    shouldThrow<ProductSourceUnavailableException> { adapter.lookup(listOf(1)) }
                }
                val sentBeforeOpen = order.queries.size
                shouldThrow<ProductSourceUnavailableException> { adapter.lookup(listOf(1)) }

                order.queries.size shouldBe sentBeforeOpen
                statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "ok") shouldBe 1
                statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "busy") shouldBe FAILURES.toLong()
                statistics.countOf(ViewingMetric.ORDER_LOOKUPS, "circuit_open") shouldBe 1
            }
        }
    }) {
    companion object {
        private const val FAILURES = 4
    }
}
