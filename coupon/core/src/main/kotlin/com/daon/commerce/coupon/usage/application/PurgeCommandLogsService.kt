package com.daon.commerce.coupon.usage.application

import com.daon.commerce.coupon.usage.application.port.CommandLogRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class PurgeCommandLogsService(
    private val commandLogRepository: CommandLogRepository,
    private val clock: Clock,
) {
    operator fun invoke(): Int {
        return commandLogRepository.purgeClosed(before = clock.instant().minus(RETENTION), limit = BATCH_SIZE)
    }

    companion object {
        const val BATCH_SIZE = 500
        val RETENTION: Duration = Duration.ofDays(30)
    }
}
