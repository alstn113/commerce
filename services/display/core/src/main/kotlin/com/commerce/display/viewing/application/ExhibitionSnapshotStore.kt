package com.commerce.display.viewing.application

import com.commerce.display.viewing.domain.ExhibitionSnapshot
import com.commerce.display.viewing.domain.SnapshotSaveOutcome

interface ExhibitionSnapshotStore {
    fun findLocal(exhibitionId: Long): ExhibitionSnapshot?

    fun findShared(exhibitionId: Long): ExhibitionSnapshot?

    fun ensureStorable(snapshot: ExhibitionSnapshot)

    fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome
}
