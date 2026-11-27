package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.domain.SnapshotSaveOutcome

interface PopularSnapshotRepository {
    fun find(): PopularSnapshot?

    fun save(
        snapshot: PopularSnapshot,
        lockToken: String,
    ): SnapshotSaveOutcome
}
