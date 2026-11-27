package commerce.coupon.firstcome.application

import commerce.coupon.common.application.exception.CouponSoldOutException
import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.application.exception.AlreadyEnteredException
import commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import commerce.coupon.firstcome.application.exception.NotAdmittedException
import commerce.coupon.firstcome.application.exception.NotFirstComeException
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.coupon.firstcome.application.port.IssueRequestPublisher
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

@Service
class EnterFirstComeService(
    private val firstComeGate: FirstComeGate,
    private val firstComeEntryRepository: FirstComeEntryRepository,
    private val issueRequestPublisher: IssueRequestPublisher,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(command: EnterFirstComeCommand) {
        val templateId = command.templateId
        val userId = command.userId
        val now = clock.instant()
        val entry =
            try {
                firstComeGate.enter(templateId = templateId, userId = userId, now = now)
            } catch (exception: Exception) {
                log.warn("first-come gate unavailable: {}", exception.message)
                throw FirstComeGateUnavailableException(exception)
            }
        when (entry) {
            FirstComeGate.Entry.NOT_FIRST_COME -> {
                throw NotFirstComeException(templateId)
            }

            FirstComeGate.Entry.SOLD_OUT -> {
                throw CouponSoldOutException(templateId)
            }

            FirstComeGate.Entry.NOT_ADMITTED -> {
                throw NotAdmittedException(templateId = templateId, userId = userId)
            }

            FirstComeGate.Entry.ALREADY -> {
                resumeAcceptIfNotRecorded(templateId = templateId, userId = userId, now = now)
            }

            FirstComeGate.Entry.WON -> {
                accept(templateId = templateId, userId = userId, now = now)
            }
        }
    }

    private fun resumeAcceptIfNotRecorded(
        templateId: Long,
        userId: Long,
        now: Instant,
    ) {
        val existing =
            try {
                firstComeEntryRepository.find(templateId = templateId, userId = userId)
            } catch (exception: Exception) {
                log.warn("first-come entry lookup failed t={} u={}: {}", templateId, userId, exception.message)
                throw EntryAcceptUnavailableException(exception)
            }
        if (existing != null) {
            throw AlreadyEnteredException(templateId = templateId, userId = userId)
        }
        accept(templateId = templateId, userId = userId, now = now)
    }

    private fun accept(
        templateId: Long,
        userId: Long,
        now: Instant,
    ) {
        try {
            firstComeEntryRepository.accept(templateId = templateId, userId = userId, acceptedAt = now)
        } catch (exception: Exception) {
            log.warn(
                "first-come accept record failed t={} u={}, retry will resume: {}",
                templateId,
                userId,
                exception.message,
            )
            throw EntryAcceptUnavailableException(exception)
        }
        val issueCommand = IssueFirstComeCommand(templateId = templateId, userId = userId, requestedAt = now)
        runCatching { issueRequestPublisher.publish(issueCommand) }
            .onFailure { exception ->
                log.warn(
                    "issue queue failed t={} u={}, republish job will retry: {}",
                    templateId,
                    userId,
                    exception.message,
                )
            }
    }
}
