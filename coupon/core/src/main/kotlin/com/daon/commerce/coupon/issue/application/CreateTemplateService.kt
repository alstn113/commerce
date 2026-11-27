package com.daon.commerce.coupon.issue.application

import com.daon.commerce.coupon.common.application.port.FirstComeGatePort
import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.coupon.common.domain.DiscountPolicy
import com.daon.commerce.coupon.common.domain.firstComeEndOf
import com.daon.commerce.coupon.issue.application.dto.CreateTemplateCommand
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.time.Instant

@Service
class CreateTemplateService(
    private val templateRepository: TemplateRepository,
    private val firstComeGatePort: FirstComeGatePort,
    private val clock: Clock,
) {
    @Transactional
    operator fun invoke(command: CreateTemplateCommand): Long {
        require(command.maxIssueCount > 0) { "maxIssueCount" }
        require(command.validDays > 0) { "validDays" }
        val discountPolicy =
            DiscountPolicy(
                type = command.discountType,
                value = command.discountValue,
                maxDiscount = command.maxDiscount,
                minOrderAmount = command.minOrderAmount,
            )
        val createdAt = clock.instant()
        val templateId =
            templateRepository.create(
                name = command.name,
                discountPolicy = discountPolicy,
                maxIssueCount = command.maxIssueCount,
                validDays = command.validDays,
                firstCome = command.firstCome,
                createdAt = createdAt,
                waitingRoom = command.firstCome && command.waitingRoom,
            )
        if (command.firstCome) {
            openFirstComeAfterCommit(
                templateId = templateId,
                command = command,
                until = firstComeEndOf(createdAt = createdAt, validDays = command.validDays),
            )
        }
        return templateId
    }

    private fun openFirstComeAfterCommit(
        templateId: Long,
        command: CreateTemplateCommand,
        until: Instant,
    ) {
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCommit() {
                    firstComeGatePort.open(
                        templateId = templateId,
                        maxIssueCount = command.maxIssueCount,
                        until = until,
                        waitingRoom = command.waitingRoom,
                    )
                }
            },
        )
    }
}
