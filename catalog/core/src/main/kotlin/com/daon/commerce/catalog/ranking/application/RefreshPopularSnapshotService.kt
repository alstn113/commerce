package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.dto.RefreshPopularSnapshotResult
import org.springframework.stereotype.Service

@Service
class RefreshPopularSnapshotService(private val popularSnapshotRefreshHandler: PopularSnapshotRefreshHandler) {
    operator fun invoke(): RefreshPopularSnapshotResult {
        return popularSnapshotRefreshHandler.refresh(requireStale = false)
    }
}
