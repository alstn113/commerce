package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.daon.commerce.display.viewing.application.port.ExhibitionHeadPort
import com.daon.commerce.display.viewing.domain.ExhibitionHead
import com.daon.commerce.display.viewing.domain.HeadReading
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

class FakeExhibitionHeadPort(private val monotonicClock: FakeMonotonicClock) : ExhibitionHeadPort {
    val readings = CopyOnWriteArrayList<HeadReading>()
    var failure: ExhibitionUnavailableException? = null
    var reads = 0
    var freshReads = 0
    var freshReading: HeadReading? = null
    var freshFailure: ExhibitionUnavailableException? = null

    override fun read(exhibitionId: Long): HeadReading {
        reads += 1
        failure?.let { exception -> throw exception }
        return readings[minOf(reads - 1, readings.lastIndex)]
    }

    override fun readFresh(exhibitionId: Long): HeadReading {
        freshReads += 1
        failure?.let { exception -> throw exception }
        freshFailure?.let { exception -> throw exception }
        return freshReading ?: readings[readings.lastIndex]
    }

    fun always(reading: HeadReading) {
        readings.clear()
        readings += reading
        reads = 0
    }

    fun absent(): HeadReading {
        return HeadReading(head = null, confirmedAtNanos = monotonicClock.nanoTime(), clockOffset = Duration.ZERO)
    }

    fun readingOf(
        startAt: Instant,
        endAt: Instant,
        status: DisplayStatus = DisplayStatus.PUBLISHED,
        contentVersion: Long = 7,
        minServeVersion: Long = 1,
        confirmedAge: Duration = Duration.ZERO,
        clockOffset: Duration = Duration.ZERO,
    ): HeadReading {
        return HeadReading(
            head = ExhibitionHead(
                status = status,
                startAt = startAt,
                endAt = endAt,
                contentVersion = contentVersion,
                minServeVersion = minServeVersion,
            ),
            confirmedAtNanos = monotonicClock.nanoTime() - confirmedAge.toNanos(),
            clockOffset = clockOffset,
        )
    }
}
