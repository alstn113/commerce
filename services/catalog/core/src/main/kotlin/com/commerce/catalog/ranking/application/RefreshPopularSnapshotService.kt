package com.commerce.catalog.ranking.application

import com.commerce.catalog.common.domain.ProductStatus
import com.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import com.commerce.catalog.ranking.application.exception.OrderUnavailableException
import com.commerce.catalog.ranking.domain.PopularProduct
import com.commerce.catalog.ranking.domain.PopularSnapshot
import com.commerce.catalog.ranking.domain.RankedProduct
import com.commerce.catalog.ranking.domain.SnapshotSaveOutcome
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class RefreshPopularSnapshotService(
    private val rankingBucketRepository: RankingBucketRepository,
    private val rankingRebuildRepository: RankingRebuildRepository,
    private val popularSnapshotRepository: PopularSnapshotRepository,
    private val productStatusReader: ProductStatusReader,
    private val rankingPolicy: RankingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // 왜: 스케줄러의 임대(ShedLock)가 막지 못한 겹침(임대 만료·직접 호출)에도 저장은 Lua 한 번에 통째로 바뀌고 더 새 스냅샷을 옛 것이 덮지 않는다
    operator fun invoke(): RefreshPopularSnapshotResult {
        try {
            return build()
        } catch (exception: OrderUnavailableException) {
            log.warn("popular refresh kept the old snapshot: {}", exception.message)
            return RefreshPopularSnapshotResult.ORDER_UNAVAILABLE
        } catch (exception: DataAccessException) {
            log.warn("popular refresh failed: {}", exception.javaClass.simpleName)
            return RefreshPopularSnapshotResult.STORAGE_UNAVAILABLE
        }
    }

    private fun build(): RefreshPopularSnapshotResult {
        val now = clock.instant()
        if (rankingRebuildRepository.readyAt() == null) {
            return RefreshPopularSnapshotResult.NOT_READY
        }
        val candidates = rankingBucketRepository
            .topCandidates(rankingPolicy.window.bucketsAt(now), rankingPolicy.candidates)
            .sortedWith(compareByDescending<RankedProduct> { candidate -> candidate.score }.thenBy { it.productId })
        val statuses = productStatusReader
            .lookup(candidates.map { candidate -> candidate.productId })
            .filter { status -> status.status == ProductStatus.ON_SALE }
            .associateBy { status -> status.productId }
        val items = candidates
            .mapNotNull { candidate -> statuses[candidate.productId] }
            .take(rankingPolicy.snapshotSize)
            .map { status -> PopularProduct(productId = status.productId, name = status.name, price = status.price) }
        val snapshot = PopularSnapshot(
            builtAt = now,
            softUntil = now.plus(rankingPolicy.softTtl),
            items = items,
        )
        return when (popularSnapshotRepository.save(snapshot)) {
            SnapshotSaveOutcome.SAVED -> RefreshPopularSnapshotResult.REFRESHED
            SnapshotSaveOutcome.NEWER_EXISTS -> RefreshPopularSnapshotResult.NEWER_EXISTS
        }
    }
}
