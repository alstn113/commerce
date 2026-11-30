package com.commerce.catalog.search.infra.metrics

import com.commerce.catalog.common.infra.metrics.BacklogAgeMeterBinder
import com.commerce.catalog.search.application.IndexFreshnessReader
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Instant

@Component
class IndexLagMeterBinder(private val indexFreshnessReader: IndexFreshnessReader, clock: Clock) :
    BacklogAgeMeterBinder(
        clock = clock,
        pipeline = "index-lag",
        threadName = "catalog-index-lag",
    ) {
    override fun readLastObservedAt(): Instant? {
        return indexFreshnessReader.lastIndexedOccurredAt()
    }
}
