package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.application.exception.SnapshotTooLargeException
import com.daon.commerce.display.viewing.application.port.ExhibitionSnapshotPort
import com.daon.commerce.display.viewing.domain.ExhibitionSnapshot
import com.daon.commerce.display.viewing.domain.SnapshotSaveOutcome
import org.springframework.dao.QueryTimeoutException
import java.util.concurrent.ConcurrentHashMap

class InMemoryExhibitionSnapshotPort : ExhibitionSnapshotPort {
    val local = ConcurrentHashMap<Long, ExhibitionSnapshot>()
    val shared = ConcurrentHashMap<Long, ExhibitionSnapshot>()

    @Volatile var sharedDown = false

    @Volatile var tooLarge = false

    @Volatile var onFindShared: () -> Unit = {}

    override fun findLocal(exhibitionId: Long): ExhibitionSnapshot? {
        return local[exhibitionId]
    }

    override fun findShared(exhibitionId: Long): ExhibitionSnapshot? {
        onFindShared()
        if (sharedDown) {
            throw QueryTimeoutException("redis is down")
        }
        return shared[exhibitionId]
    }

    override fun ensureStorable(snapshot: ExhibitionSnapshot) {
        if (tooLarge) {
            throw SnapshotTooLargeException(snapshot.exhibitionId, bytes = 1)
        }
    }

    override fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome {
        if (tooLarge) {
            throw SnapshotTooLargeException(snapshot.exhibitionId, bytes = 1)
        }
        local[snapshot.exhibitionId] = snapshot
        if (sharedDown) {
            throw QueryTimeoutException("redis is down")
        }
        shared[snapshot.exhibitionId] = snapshot
        return SnapshotSaveOutcome.SAVED
    }
}
