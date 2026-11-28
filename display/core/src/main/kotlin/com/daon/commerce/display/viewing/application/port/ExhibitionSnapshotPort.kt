package com.daon.commerce.display.viewing.application.port

import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.SnapshotSaveOutcome

interface ExhibitionSnapshotPort {
    fun findLocal(exhibitionId: Long): ExhibitionSnapshot?

    fun findShared(exhibitionId: Long): ExhibitionSnapshot?

    fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome
}
