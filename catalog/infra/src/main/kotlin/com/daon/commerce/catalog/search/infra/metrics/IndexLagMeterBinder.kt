package com.daon.commerce.catalog.search.infra.metrics

import com.daon.commerce.catalog.common.infra.metrics.BacklogAgeMeterBinder
import com.daon.commerce.catalog.search.application.port.IndexFreshnessPort
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class IndexLagMeterBinder(private val indexFreshnessPort: IndexFreshnessPort, clock: Clock) :
    BacklogAgeMeterBinder(
        clock = clock,
        pipeline = "index-lag",
        threadName = "catalog-index-lag",
    ) {
    override fun readLastObservedAt(): Instant? {
        return indexFreshnessPort.lastIndexedOccurredAt()
    }
}
