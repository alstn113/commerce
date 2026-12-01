package com.commerce.coupon.issue.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.common.domain.DiscountPolicy
import com.commerce.coupon.common.domain.firstComeEndOf
import com.commerce.coupon.issue.application.dto.CreateTemplateCommand
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.time.Instant

@Service
class CreateTemplateService(
    private val templateRepository: TemplateRepository,
    private val firstComeGate: FirstComeGate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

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

    private fun openFirstComeAfterCommit(templateId: Long, command: CreateTemplateCommand, until: Instant) {
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                // 왜: 템플릿은 이미 커밋됐으니 실패로 응답하면 재시도가 행사를 하나 더 만든다. 여는 일은 DB를 보고 다시 여는 복구 배치가 마친다
                override fun afterCommit() {
                    try {
                        firstComeGate.open(
                            templateId = templateId,
                            maxIssueCount = command.maxIssueCount,
                            until = until,
                            waitingRoom = command.waitingRoom,
                        )
                    } catch (exception: RuntimeException) {
                        log.warn(
                            "first-come open failed template={} error={}, republish job will retry",
                            templateId,
                            exception.javaClass.simpleName,
                        )
                    }
                }
            },
        )
    }
}
