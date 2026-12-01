package com.commerce.coupon.issue.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.issue.application.dto.CreateTemplateCommand
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class CreateTemplateServiceTest :
    DescribeSpec({
        val command = CreateTemplateCommand(
            name = "선착순",
            discountType = "FIXED",
            discountValue = 1_000,
            maxDiscount = null,
            minOrderAmount = 0,
            maxIssueCount = 100,
            validDays = 7,
            firstCome = true,
            waitingRoom = false,
        )

        describe("선착순 템플릿이 커밋된 뒤 행사를 여는 데 실패하면") {
            it("예외를 던지지 않고 만든 템플릿 ID를 돌려준다(여는 일은 복구 배치가 맡음)") {
                val templateRepository = mockk<TemplateRepository> {
                    every { create(any(), any(), any(), any(), any(), any(), any()) } returns 42
                }
                val firstComeGate = mockk<FirstComeGate> {
                    every { open(any(), any(), any(), any(), any()) } throws IllegalStateException("valkey timeout")
                }
                val service = CreateTemplateService(
                    templateRepository = templateRepository,
                    firstComeGate = firstComeGate,
                    clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC),
                )

                TransactionSynchronizationManager.initSynchronization()
                try {
                    service(command) shouldBe 42
                    TransactionSynchronizationManager.getSynchronizations().forEach { it.afterCommit() }
                } finally {
                    TransactionSynchronizationManager.clearSynchronization()
                }

                verify(exactly = 1) { firstComeGate.open(42, 100, any(), any(), false) }
            }
        }
    })
