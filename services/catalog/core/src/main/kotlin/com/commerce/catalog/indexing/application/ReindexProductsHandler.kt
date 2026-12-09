package com.commerce.catalog.indexing.application

import com.commerce.catalog.indexing.application.dto.ReindexProductsResult
import com.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import com.commerce.catalog.indexing.application.exception.ReindexFailedException
import com.commerce.catalog.indexing.domain.ProductIndexOutcome
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Clock

@Component
class ReindexProductsHandler(
    private val productIndex: ProductIndex,
    private val productScanner: ProductScanner,
    private val indexingPolicy: IndexingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun reindex(): ReindexProductsResult {
        rejectWhileAnotherIsBuilding()
        var builtIndexName: String? = null
        try {
            val indexName = productIndex.createBuildingIndex()
            builtIndexName = indexName
            if (productIndex.liveIndexName() != null) {
                awaitConsumersMirroring()
            }
            val loaded = loadAll(indexName)
            productIndex.refresh(indexName)
            val scanned = (loaded.indexed + loaded.stale).toLong()
            val actual = productIndex.documentCount(indexName)
            // 스캔 중 온 사건이 스캔에 없던 상품을 새 인덱스에 더 넣을 수 있어 같아야 하는 값이 아니라 하한이다
            if (actual < scanned) {
                throw ReindexFailedException("new index $indexName holds $actual documents, expected at least $scanned")
            }
            val previousIndexName = productIndex.swapLiveIndex(indexName)
            deleteOutdatedIndexes()
            log.info("reindexed {} products into {} (previous {})", scanned, indexName, previousIndexName)
            return ReindexProductsResult(
                indexName = indexName,
                scanned = scanned.toInt(),
                previousIndexName = previousIndexName,
            )
        } catch (exception: RuntimeException) {
            builtIndexName?.let { indexName -> discardUnlessLive(indexName) }
            throw exception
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

    // 모든 worker의 소비자가 새 인덱스를 보기 전에 스캔하면 그 사이 옛 인덱스에만 쓴 사건이 새 인덱스에서 빠진다
    private fun awaitConsumersMirroring() {
        try {
            Thread.sleep(indexingPolicy.reindexTargetPropagation.toMillis())
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ReindexFailedException("interrupted while the consumers learned about the new index", exception)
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
