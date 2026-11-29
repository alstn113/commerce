package com.daon.commerce.catalog.indexing.application

import com.daon.commerce.catalog.indexing.application.dto.ReindexProductsResult
import com.daon.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.daon.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.daon.commerce.catalog.indexing.domain.ProductIndexOutcome
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean

@Component
class ReindexProductsHandler(
    private val productIndex: ProductIndex,
    private val productScanner: ProductScanner,
    private val productEventConsumerControl: ProductEventConsumerControl,
    private val indexingPolicy: IndexingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running = AtomicBoolean(false)

    fun reindex(): ReindexProductsResult {
        if (!running.compareAndSet(false, true)) {
            throw ReindexAlreadyRunningException("a reindex is already running in this process")
        }
        try {
            return rebuild()
        } finally {
            running.set(false)
        }
    }

    private fun rebuild(): ReindexProductsResult {
        rejectWhileAnotherIsBuilding()
        var builtIndexName: String? = null
        try {
            productEventConsumerControl.pause()
            val indexName = productIndex.createBuildingIndex()
            builtIndexName = indexName
            val loaded = loadAll(indexName)
            productIndex.refresh(indexName)
            val expected = (loaded.indexed + loaded.stale).toLong()
            val actual = productIndex.documentCount(indexName)
            if (actual != expected) {
                throw ReindexFailedException("new index $indexName holds $actual documents, expected $expected")
            }
            val previousIndexName = productIndex.swapLiveIndex(indexName)
            deleteOutdatedIndexes()
            log.info("reindexed {} products into {} (previous {})", expected, indexName, previousIndexName)
            return ReindexProductsResult(
                indexName = indexName,
                scanned = expected.toInt(),
                previousIndexName = previousIndexName,
            )
        } catch (exception: RuntimeException) {
            builtIndexName?.let { indexName -> discardUnlessLive(indexName) }
            throw exception
        } finally {
            productEventConsumerControl.resume()
        }
    }

    private fun rejectWhileAnotherIsBuilding() {
        val staleBefore = clock.instant().minus(indexingPolicy.staleBuildingAfter)
        val (stale, fresh) = productIndex.buildingIndexes().partition { index ->
            index.startedAt.isBefore(staleBefore)
        }
        stale.forEach { index ->
            log.warn("deleting stale building index {}", index.name)
            productIndex.deleteIndex(index.name)
        }
        if (fresh.isNotEmpty()) {
            throw ReindexAlreadyRunningException("index ${fresh.first().name} is still building")
        }
    }

    private fun loadAll(indexName: String): ProductIndexOutcome {
        var outcome = ProductIndexOutcome.EMPTY
        var afterId = 0L
        while (true) {
            val page = productScanner.scan(afterId = afterId, size = indexingPolicy.scanPageSize)
            if (page.documents.isNotEmpty()) {
                val pageOutcome = productIndex.indexInto(indexName, page.documents)
                failOnRejected(pageOutcome)
                outcome += pageOutcome
            }
            val nextAfterId = page.nextAfterId ?: break
            if (nextAfterId <= afterId) {
                throw ReindexFailedException("the product scan did not advance past $afterId")
            }
            afterId = nextAfterId
        }
        return outcome
    }

    private fun failOnRejected(pageOutcome: ProductIndexOutcome) {
        if (pageOutcome.rejectedProductIds.isEmpty()) {
            return
        }
        val sample = pageOutcome.rejectedProductIds.take(REJECTED_SAMPLE_SIZE)
        log.error("ALERT reindex stopped because the index rejected {} products, e.g. {}", sample.size, sample)
        throw ReindexFailedException(
            "the index rejected ${pageOutcome.rejectedProductIds.size} products, e.g. $sample",
        )
    }

    private fun deleteOutdatedIndexes() {
        try {
            productIndex.deleteOutdatedIndexes(indexingPolicy.retainedOldIndexes)
        } catch (exception: RuntimeException) {
            log.warn("old indexes could not be deleted: {}", exception.javaClass.simpleName)
        }
    }

    private fun discardUnlessLive(indexName: String) {
        try {
            if (productIndex.liveIndexName() != indexName) {
                productIndex.deleteIndex(indexName)
            }
        } catch (exception: RuntimeException) {
            log.warn("index {} could not be discarded: {}", indexName, exception.javaClass.simpleName)
        }
    }

    companion object {
        private const val REJECTED_SAMPLE_SIZE = 10
    }
}
