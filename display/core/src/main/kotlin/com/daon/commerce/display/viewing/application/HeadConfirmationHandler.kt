package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.common.application.port.MonotonicClockPort
import com.daon.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import com.daon.commerce.display.viewing.application.port.ExhibitionHeadPort
import com.daon.commerce.display.viewing.domain.HeadReading
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class HeadConfirmationHandler(
    private val exhibitionHeadPort: ExhibitionHeadPort,
    private val monotonicClockPort: MonotonicClockPort,
    private val viewingPolicy: ViewingPolicy,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun read(exhibitionId: Long): HeadReading {
        return confirmed(exhibitionHeadPort.read(exhibitionId))
    }

    fun readFresh(exhibitionId: Long): HeadReading {
        return confirmed(exhibitionHeadPort.readFresh(exhibitionId))
    }

    fun ageOf(reading: HeadReading): Duration {
        return Duration.ofNanos(monotonicClockPort.nanoTime() - reading.confirmedAtNanos)
    }

    fun requireWithinLease(reading: HeadReading) {
        if (ageOf(reading) > viewingPolicy.headLease) {
            throw ExhibitionUnavailableException("head confirmation is older than the lease")
        }
    }

    private fun confirmed(reading: HeadReading): HeadReading {
        requireWithinLease(reading)
        val tolerance = viewingPolicy.clockTolerance
        if (tolerance != null && reading.clockOffset.abs() > tolerance) {
            log.error("ALERT instance clock differs from the database by {}", reading.clockOffset)
            throw ExhibitionUnavailableException("instance clock is off")
        }
        return reading
    }
}
