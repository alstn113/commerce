package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.domain.PopularSnapshot
import com.daon.commerce.catalog.ranking.domain.SnapshotSaveOutcome

interface PopularSnapshotRepository {
    fun find(): PopularSnapshot?

    fun save(snapshot: PopularSnapshot, lockToken: String): SnapshotSaveOutcome
}
