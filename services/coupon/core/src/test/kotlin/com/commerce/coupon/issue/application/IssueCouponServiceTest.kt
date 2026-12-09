package com.commerce.coupon.issue.application

import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.common.application.UserCouponRepository
import com.commerce.coupon.common.application.exception.CouponSoldOutException
import com.commerce.coupon.common.domain.CouponTemplate
import com.commerce.coupon.issue.application.dto.IssueCouponCommand
import com.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import com.commerce.coupon.issue.application.exception.FirstComeIssueRequestRequiredException
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock

class IssueCouponServiceTest :
    DescribeSpec({
        val template = CouponTemplate(id = 1, maxIssueCount = 2, validDays = 7)
        val command = IssueCouponCommand(templateId = 1, userId = 7)

        fun templateRepositoryOf(issuingTemplate: CouponTemplate, issuedCount: Int): TemplateRepository {
            return mockk {
                every { find(1) } returns issuingTemplate
                every { findIssuedCount(1) } returns issuedCount
                every { lockIssuedCount(1) } returns issuedCount
                every { incrementIssuedCount(1) } returns true
            }
        }

        fun userCouponRepositoryOf(existingCouponId: Long?): UserCouponRepository {
            return mockk {
                every { findIdByIssueKey("7:1") } returns existingCouponId
                every { insert(any(), any(), any(), any(), any(), any(), any()) } returns 11
            }
        }

        fun serviceOf(
            templateRepository: TemplateRepository,
            userCouponRepository: UserCouponRepository,
        ): IssueCouponService {
            return IssueCouponService(
                templateRepository = templateRepository,
                userCouponRepository = userCouponRepository,
                clock = Clock.systemUTC(),
            )
        }

        describe("일반 발급 판정") {
            it("한도 안이고 받은 적이 없으면 발급한다") {
                val templateRepository = templateRepositoryOf(issuingTemplate = template, issuedCount = 1)
                val service = serviceOf(templateRepository, userCouponRepositoryOf(existingCouponId = null))
                service(command).userCouponId shouldBe 11
                verify(exactly = 1) { templateRepository.incrementIssuedCount(1) }
            }
            it("이미 받았으면 기존 쿠폰 ID로 거절한다") {
                val service =
                    serviceOf(
                        templateRepositoryOf(issuingTemplate = template, issuedCount = 0),
                        userCouponRepositoryOf(existingCouponId = 9),
                    )
                shouldThrow<CouponAlreadyIssuedException> { service(command) }.userCouponId shouldBe 9
            }
            it("이미 받았으면 매진이어도 기존 쿠폰을 먼저 알려 준다") {
                val service =
                    serviceOf(
                        templateRepositoryOf(issuingTemplate = template, issuedCount = 2),
                        userCouponRepositoryOf(existingCouponId = 9),
                    )
                shouldThrow<CouponAlreadyIssuedException> { service(command) }.userCouponId shouldBe 9
            }
            it("발급 수가 한도에 닿으면 잠그지 않고 매진으로 거절한다") {
                val templateRepository = templateRepositoryOf(issuingTemplate = template, issuedCount = 2)
                val service = serviceOf(templateRepository, userCouponRepositoryOf(existingCouponId = null))
                shouldThrow<CouponSoldOutException> { service(command) }
                verify(exactly = 0) { templateRepository.lockIssuedCount(any()) }
            }
            it("선착순 템플릿은 동기 발급하지 않고 응모로 보낸다") {
                val service =
                    serviceOf(
                        templateRepositoryOf(issuingTemplate = template.copy(firstCome = true), issuedCount = 0),
                        userCouponRepositoryOf(existingCouponId = 9),
                    )
                shouldThrow<FirstComeIssueRequestRequiredException> { service(command) }
            }
        }
    })
