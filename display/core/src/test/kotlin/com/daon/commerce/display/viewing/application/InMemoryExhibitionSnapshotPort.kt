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
        val found = shared[exhibitionId]
        if (found != null) {
            local.merge(exhibitionId, found) { current, candidate ->
                if (candidate.isNewerThan(current)) candidate else current
            }
        }
        return found
    }

    override fun ensureStorable(snapshot: ExhibitionSnapshot) {
        if (tooLarge) {
            throw SnapshotTooLargeException(snapshot.exhibitionId, bytes = 1)
        }
    }

    override fun save(snapshot: ExhibitionSnapshot): SnapshotSaveOutcome {
        ensureStorable(snapshot)
        if (sharedDown) {
            local[snapshot.exhibitionId] = snapshot
            throw QueryTimeoutException("redis is down")
        }
        val existing = shared[snapshot.exhibitionId]
        if (existing != null && !snapshot.isNewerThan(existing)) {
            return SnapshotSaveOutcome.NEWER_EXISTS
        }
        local[snapshot.exhibitionId] = snapshot
        shared[snapshot.exhibitionId] = snapshot
        return SnapshotSaveOutcome.SAVED
    }
}
