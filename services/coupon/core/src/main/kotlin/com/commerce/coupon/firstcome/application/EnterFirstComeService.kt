package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.PendingIssueRequest
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import com.commerce.coupon.firstcome.application.exception.IssueRequestAcceptanceUnavailableException
import com.commerce.coupon.firstcome.application.exception.NotFirstComeException
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class EnterFirstComeService(
    private val firstComeGate: FirstComeGate,
    private val publishIssueRequest: PublishIssueRequest,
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
            FirstComeGate.Decision.NotFirstCome -> {
                throw NotFirstComeException(templateId)
            }

            FirstComeGate.Decision.SoldOut -> {
                throw CouponSoldOutException(templateId)
            }

            is FirstComeGate.Decision.Accepted -> {
                val issueCommand = IssueFirstComeCommand(templateId, userId, decision.requestedAt)
                val pending = PendingIssueRequest(decision.streamId, issueCommand)
                try {
                    publishIssueRequest(pending)
                } catch (exception: Exception) {
                    throw IssueRequestAcceptanceUnavailableException(exception)
                }
            }
        }
    }
}
