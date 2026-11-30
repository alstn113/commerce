package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.application.ExhibitionRepository
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class PrimeUpcomingExhibitionsService(
    private val exhibitionRepository: ExhibitionRepository,
    private val exhibitionSnapshotStore: ExhibitionSnapshotStore,
    private val assembleExhibitionHandler: AssembleExhibitionHandler,
    private val viewingPolicy: ViewingPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        val upcoming = try {
            exhibitionRepository.findPublishedStartingBetween(now, now.plus(viewingPolicy.primeAhead))
        } catch (exception: DataAccessException) {
            log.warn("upcoming exhibitions could not be read: {}", exception.javaClass.simpleName)
            return 0
        }
        val stale = upcoming.filterNot { outline ->
            val local = exhibitionSnapshotStore.findLocal(outline.id)
            local != null && local.version >= outline.minServeVersion && !local.isSoftExpiredAt(now)
        }
        stale.forEach { outline ->
            assembleExhibitionHandler.refreshInBackground(outline.id, AssemblyTrigger.PREWARM, outline.minServeVersion)
        }
        return stale.size
    }
}
