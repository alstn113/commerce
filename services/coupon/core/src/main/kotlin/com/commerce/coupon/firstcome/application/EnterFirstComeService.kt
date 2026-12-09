package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.commerce.coupon.firstcome.application.exception.IssueRequestAcceptanceUnavailableException
import com.commerce.coupon.firstcome.application.exception.NotFirstComeException
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class EnterFirstComeService(
    private val firstComeGate: FirstComeGate,
    private val issueRequestPublisher: IssueRequestPublisher,
    private val clock: Clock,
) {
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

            FirstComeGate.Decision.SLOT_ALREADY_CLAIMED, FirstComeGate.Decision.SLOT_CLAIMED -> {
                val issueCommand = IssueFirstComeCommand(templateId = templateId, userId = userId, requestedAt = now)
                try {
                    issueRequestPublisher.publish(issueCommand)
                } catch (exception: Exception) {
                    throw IssueRequestAcceptanceUnavailableException(exception)
                }
            }
        }
    }
}
