package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.dto.FirstComeEvent
import com.daon.commerce.coupon.common.application.port.FirstComeGatePort
import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import com.daon.commerce.coupon.firstcome.application.port.IssueRequestPublishPort
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@Service
class RepublishFirstComeService(
    private val firstComeGatePort: FirstComeGatePort,
    private val templateRepository: TemplateRepository,
    private val firstComeEntryRepository: FirstComeEntryRepository,
    private val issueRequestPublishPort: IssueRequestPublishPort,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val brokenSinceByTemplateId = ConcurrentHashMap<Long, Instant>()

    operator fun invoke(): Int {
        val now = clock.instant()
        val events = templateRepository.openFirstComeEvents(now)
        brokenSinceByTemplateId.keys.retainAll(events.map { event -> event.templateId }.toSet())
        for (event in events) {
            rebuildBrokenGate(event = event, now = now)
        }
        var sentCount = 0
        for (command in firstComeEntryRepository.dueForRepublish(now = now, limit = BATCH_SIZE)) {
            if (republish(command = command, now = now)) {
                sentCount++
            }
        }
        if (sentCount > 0) {
            log.warn("republished {} first-come entries without a result", sentCount)
        }
        return sentCount
    }

    private fun rebuildBrokenGate(
        event: FirstComeEvent,
        now: Instant,
    ) {
        val templateId = event.templateId
        if (isOpen(templateId)) {
            brokenSinceByTemplateId.remove(templateId)
            return
        }
        val brokenSince = brokenSinceByTemplateId.putIfAbsent(templateId, now) ?: now
        if (Duration.between(brokenSince, now) < REBUILD_GRACE) {
            return
        }
        try {
            firstComeGatePort.open(
                templateId = templateId,
                maxIssueCount = event.maxIssueCount,
                until = event.until,
                takenUserIds = firstComeEntryRepository.takenUsers(templateId),
                waitingRoom = event.waitingRoom,
            )
        } catch (exception: Exception) {
            log.warn("first-come event {} rebuild failed: {}", templateId, exception.message)
            return
        }
        brokenSinceByTemplateId.remove(templateId)
        log.warn("first-come event {} was broken in Redis, rebuilt from DB and opened", templateId)
    }

    private fun isOpen(templateId: Long): Boolean {
        try {
            return firstComeGatePort.isOpen(templateId)
        } catch (exception: Exception) {
            log.warn("first-come event {} gate check failed, treat as open: {}", templateId, exception.message)
            return true
        }
    }

    private fun republish(
        command: IssueFirstComeCommand,
        now: Instant,
    ): Boolean {
        val sent = publish(command)
        val attemptCount = markRepublished(command = command, now = now)
        if (attemptCount == ALERT_AFTER_ATTEMPTS) {
            log.error(
                "ALERT first-come entry t={} u={} republished {} times without a result",
                command.templateId,
                command.userId,
                attemptCount,
            )
        }
        return sent
    }

    private fun publish(command: IssueFirstComeCommand): Boolean {
        try {
            issueRequestPublishPort.publish(command)
            return true
        } catch (exception: Exception) {
            log.warn("republish t={} u={} failed: {}", command.templateId, command.userId, exception.message)
            return false
        }
    }

    private fun markRepublished(
        command: IssueFirstComeCommand,
        now: Instant,
    ): Int {
        try {
            return firstComeEntryRepository.markRepublished(
                templateId = command.templateId,
                userId = command.userId,
                republishedAt = now,
            )
        } catch (exception: Exception) {
            log.warn("republish t={} u={} could not be pushed back", command.templateId, command.userId, exception)
            return 0
        }
    }

    companion object {
        const val BATCH_SIZE = 500
        const val ALERT_AFTER_ATTEMPTS = 10
        val REBUILD_GRACE: Duration = Duration.ofSeconds(10)
    }
}
