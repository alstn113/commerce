package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.exception.CouponSoldOutException
import com.daon.commerce.coupon.common.application.port.FirstComeGatePort
import com.daon.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.exception.AlreadyEnteredException
import com.daon.commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import com.daon.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.daon.commerce.coupon.firstcome.application.exception.NotAdmittedException
import com.daon.commerce.coupon.firstcome.application.exception.NotFirstComeException
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import com.daon.commerce.coupon.firstcome.application.port.IssueRequestPublishPort
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

@Service
class EnterFirstComeService(
    private val firstComeGatePort: FirstComeGatePort,
    private val firstComeEntryRepository: FirstComeEntryRepository,
    private val issueRequestPublishPort: IssueRequestPublishPort,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(command: EnterFirstComeCommand) {
        val templateId = command.templateId
        val userId = command.userId
        val now = clock.instant()
        val entry =
            try {
                firstComeGatePort.enter(templateId = templateId, userId = userId, now = now)
            } catch (exception: Exception) {
                log.warn("first-come gate unavailable: {}", exception.message)
                throw FirstComeGateUnavailableException(exception)
            }
        when (entry) {
            FirstComeGatePort.Entry.NOT_FIRST_COME -> {
                throw NotFirstComeException(templateId)
            }

            FirstComeGatePort.Entry.SOLD_OUT -> {
                throw CouponSoldOutException(templateId)
            }

            FirstComeGatePort.Entry.NOT_ADMITTED -> {
                throw NotAdmittedException(templateId = templateId, userId = userId)
            }

            FirstComeGatePort.Entry.ALREADY -> {
                resumeAccept(templateId = templateId, userId = userId, now = now)
            }

            FirstComeGatePort.Entry.WON -> {
                accept(templateId = templateId, userId = userId, now = now)
            }
        }
    }

    private fun resumeAccept(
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
        try {
            issueRequestPublishPort.publish(issueCommand)
        } catch (exception: Exception) {
            log.warn(
                "issue queue failed t={} u={}, republish job will retry: {}",
                templateId,
                userId,
                exception.message,
            )
        }
    }
}
