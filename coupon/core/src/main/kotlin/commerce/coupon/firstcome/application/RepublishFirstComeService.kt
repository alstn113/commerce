package commerce.coupon.firstcome.application

import commerce.coupon.common.application.dto.FirstComeEvent
import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.coupon.firstcome.application.port.IssueRequestPublisher
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

@Service
class RepublishFirstComeService(
    private val firstComeGate: FirstComeGate,
    private val templateRepository: TemplateRepository,
    private val firstComeEntryRepository: FirstComeEntryRepository,
    private val issueRequestPublisher: IssueRequestPublisher,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val brokenSinceByTemplateId = ConcurrentHashMap<Long, Instant>()

    operator fun invoke(): Int {
        val now = clock.instant()
        val events = templateRepository.openFirstComeEvents(now)
        brokenSinceByTemplateId.keys.retainAll(events.map { event -> event.templateId }.toSet())
        for (event in events) {
            reopenIfBrokenTwice(event = event, now = now)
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

    private fun reopenIfBrokenTwice(
        event: FirstComeEvent,
        now: Instant,
    ) {
        val templateId = event.templateId
        val open = runCatching { firstComeGate.isOpen(templateId) }.getOrDefault(true)
        if (open) {
            brokenSinceByTemplateId.remove(templateId)
            return
        }
        val brokenSince = brokenSinceByTemplateId.putIfAbsent(templateId, now) ?: now
        if (Duration.between(brokenSince, now) < REBUILD_GRACE) {
            return
        }
        runCatching {
            firstComeGate.open(
                templateId = templateId,
                maxIssueCount = event.maxIssueCount,
                until = event.until,
                takenUserIds = firstComeEntryRepository.takenUsers(templateId),
                waitingRoom = event.waitingRoom,
            )
        }.onSuccess {
            brokenSinceByTemplateId.remove(templateId)
            log.warn("first-come event {} was broken in Redis, rebuilt from DB and opened", templateId)
        }
    }

    private fun republish(
        command: IssueFirstComeCommand,
        now: Instant,
    ): Boolean {
        val sent =
            runCatching { issueRequestPublisher.publish(command) }
                .onFailure { exception ->
                    log.warn("republish t={} u={} failed: {}", command.templateId, command.userId, exception.message)
                }.isSuccess
        val attemptCount =
            runCatching {
                firstComeEntryRepository.markRepublished(
                    templateId = command.templateId,
                    userId = command.userId,
                    republishedAt = now,
                )
            }.onFailure { exception ->
                log.warn("republish t={} u={} could not be pushed back", command.templateId, command.userId, exception)
            }.getOrDefault(0)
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

    companion object {
        const val BATCH_SIZE = 500
        const val ALERT_AFTER_ATTEMPTS = 10
        val REBUILD_GRACE: Duration = Duration.ofSeconds(10)
    }
}
