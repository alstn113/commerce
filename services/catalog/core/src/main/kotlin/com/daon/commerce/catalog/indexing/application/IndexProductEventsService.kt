package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.IndexProductEventsCommand
import com.daon.commerce.catalog.indexing.application.dto.IndexProductEventsResult
import com.daon.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.daon.commerce.catalog.indexing.domain.ProductEventRecord
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome
import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent
import org.springframework.stereotype.Service

@Service
class IndexProductEventsService(
    private val productIndex: ProductIndex,
    private val productEventDeadLetterPublisher: ProductEventDeadLetterPublisher,
) {
    operator fun invoke(command: IndexProductEventsCommand): IndexProductEventsResult {
        val latestEvents = latestVersionPerProduct(command.events)
        var outcome = ProductIndexOutcome.EMPTY
        if (latestEvents.isNotEmpty()) {
            if (productIndex.liveIndexName() == null) {
                throw IndexUnavailableException("the live index does not exist yet, the bootstrap reindex builds it")
            }
            outcome = productIndex.index(latestEvents.map { event -> event.document })
        }
        val rejectedByIndex = latestEvents
            .filter { event -> event.document.productId in outcome.rejectedProductIds }
            .map { event -> RejectedProductEvent(origin = event.origin, reason = REJECTED_BY_INDEX) }
        val deadLetters = command.rejected + rejectedByIndex
        deadLetters.forEach { rejected -> productEventDeadLetterPublisher.publish(rejected) }
        return IndexProductEventsResult(
            received = command.events.size,
            coalesced = command.events.size - latestEvents.size,
            indexed = outcome.indexed,
            stale = outcome.stale,
            deadLettered = deadLetters.size,
        )
    }

    private fun latestVersionPerProduct(events: List<ProductEventRecord>): List<ProductEventRecord> {
        return events
            .groupBy { event -> event.document.productId }
            .values
            .map { sameProduct -> sameProduct.maxBy { event -> event.document.version } }
    }

    companion object {
        const val REJECTED_BY_INDEX = "the index rejected the document"
    }
}
