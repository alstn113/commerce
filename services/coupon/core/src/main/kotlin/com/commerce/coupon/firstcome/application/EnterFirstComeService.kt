package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.application.exception.AlreadyEnteredException
import com.commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.commerce.coupon.firstcome.application.exception.NotAdmittedException
import com.commerce.coupon.firstcome.application.exception.NotFirstComeException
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
        val decision =
            try {
                firstComeGate.enter(templateId = templateId, userId = userId, now = now)
            } catch (exception: Exception) {
                throw FirstComeGateUnavailableException(exception)
            }
        when (decision) {
            FirstComeGate.Decision.NOT_FIRST_COME -> {
                throw NotFirstComeException(templateId)
            }

            FirstComeGate.Decision.SOLD_OUT -> {
                throw CouponSoldOutException(templateId)
            }

            FirstComeGate.Decision.NOT_ADMITTED -> {
                throw NotAdmittedException(templateId = templateId, userId = userId)
            }

            FirstComeGate.Decision.SLOT_ALREADY_CLAIMED -> {
                recoverMissingAcceptance(templateId = templateId, userId = userId, now = now)
            }

            FirstComeGate.Decision.SLOT_CLAIMED -> {
                acceptAndRequestIssuance(templateId = templateId, userId = userId, now = now)
            }
        }
    }

    private fun recoverMissingAcceptance(templateId: Long, userId: Long, now: Instant) {
        val recordedEntry =
            try {
                firstComeEntryRepository.find(templateId = templateId, userId = userId)
            } catch (exception: Exception) {
                throw EntryAcceptUnavailableException(exception)
            }
        if (recordedEntry != null) {
            throw AlreadyEnteredException(templateId = templateId, userId = userId)
        }
        acceptAndRequestIssuance(templateId = templateId, userId = userId, now = now)
    }

    private fun acceptAndRequestIssuance(templateId: Long, userId: Long, now: Instant) {
        try {
            firstComeEntryRepository.accept(templateId = templateId, userId = userId, acceptedAt = now)
        } catch (exception: Exception) {
            throw EntryAcceptUnavailableException(exception)
        }
        val issueCommand = IssueFirstComeCommand(templateId = templateId, userId = userId, requestedAt = now)
        try {
            issueRequestPublisher.publish(issueCommand)
        } catch (exception: Exception) {
            log.warn(
                "issue queue failed t={} u={}, republish job will retry: {}",
                templateId,
                userId,
                exception.javaClass.simpleName,
            )
        }
    }
}
