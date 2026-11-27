package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.ReindexProductsResult
import com.daon.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.daon.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.daon.commerce.catalog.indexing.application.port.ProductEventConsumerPort
import com.daon.commerce.catalog.indexing.application.port.ProductIndexPort
import com.daon.commerce.catalog.indexing.application.port.ProductScanPort
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean

@Service
class ReindexProductsService(
    private val productIndexPort: ProductIndexPort,
    private val productScanPort: ProductScanPort,
    private val productEventConsumerPort: ProductEventConsumerPort,
    private val indexingPolicy: IndexingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running = AtomicBoolean(false)

    operator fun invoke(): ReindexProductsResult {
        if (!running.compareAndSet(false, true)) {
            throw ReindexAlreadyRunningException("a reindex is already running in this process")
        }
        try {
            return reindex()
        } finally {
            running.set(false)
        }
    }

    private fun reindex(): ReindexProductsResult {
        rejectWhileAnotherIsBuilding()
        productEventConsumerPort.pause()
        var builtIndexName: String? = null
        try {
            val indexName = productIndexPort.createBuildingIndex()
            builtIndexName = indexName
            val loaded = loadAll(indexName)
            productIndexPort.refresh(indexName)
            val expected = (loaded.indexed + loaded.stale).toLong()
            val actual = productIndexPort.documentCount(indexName)
            if (actual != expected) {
                throw ReindexFailedException("new index $indexName holds $actual documents, expected $expected")
            }
            val previousIndexName = productIndexPort.swapLiveIndex(indexName)
            deleteOutdatedIndexes()
            log.info("reindexed {} products into {} (previous {})", expected, indexName, previousIndexName)
            return ReindexProductsResult(
                indexName = indexName,
                scanned = expected.toInt() + loaded.rejectedProductIds.size,
                rejected = loaded.rejectedProductIds.size,
                previousIndexName = previousIndexName,
            )
        } catch (exception: RuntimeException) {
            builtIndexName?.let { indexName -> discardUnlessLive(indexName) }
            throw exception
        } finally {
            productEventConsumerPort.resume()
        }
    }

    private fun rejectWhileAnotherIsBuilding() {
        val staleBefore = clock.instant().minus(indexingPolicy.staleBuildingAfter)
        val (stale, fresh) = productIndexPort.buildingIndexes().partition { index ->
            index.startedAt.isBefore(staleBefore)
        }
        stale.forEach { index ->
            log.warn("deleting stale building index {}", index.name)
            productIndexPort.deleteIndex(index.name)
        }
        if (fresh.isNotEmpty()) {
            throw ReindexAlreadyRunningException("index ${fresh.first().name} is still building")
        }
    }

    private fun loadAll(indexName: String): ProductIndexOutcome {
        var outcome = ProductIndexOutcome.EMPTY
        var afterId = 0L
        while (true) {
            val page = productScanPort.scan(afterId = afterId, size = indexingPolicy.scanPageSize)
            if (page.documents.isNotEmpty()) {
                outcome += productIndexPort.indexInto(indexName, page.documents)
            }
            afterId = page.nextAfterId ?: break
        }
        if (outcome.rejectedProductIds.isNotEmpty()) {
            log.error("ALERT reindex skipped {} products the index rejected", outcome.rejectedProductIds.size)
        }
        return outcome
    }

    private fun deleteOutdatedIndexes() {
        try {
            productIndexPort.deleteOutdatedIndexes(indexingPolicy.retainedOldIndexes)
        } catch (exception: RuntimeException) {
            log.warn("old indexes could not be deleted: {}", exception.javaClass.simpleName)
        }
    }

    private fun discardUnlessLive(indexName: String) {
        try {
            if (productIndexPort.liveIndexName() != indexName) {
                productIndexPort.deleteIndex(indexName)
            }
        } catch (exception: RuntimeException) {
            log.warn("index {} could not be discarded: {}", indexName, exception.javaClass.simpleName)
        }
    }
}
