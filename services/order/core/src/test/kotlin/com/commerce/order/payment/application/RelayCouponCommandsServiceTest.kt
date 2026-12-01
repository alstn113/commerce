package com.commerce.order.payment.application

import com.commerce.order.outbox.application.CouponCommandPublisher
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.application.RelayPolicy
import com.commerce.order.outbox.application.dto.ClaimedCouponCommand
import com.commerce.order.outbox.domain.CouponCommand
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

class RelayCouponCommandsServiceTest :
    DescribeSpec({
        val now = Instant.parse("2026-11-26T03:00:00Z")
        val couponOutboxRepository = mockk<CouponOutboxRepository>(relaxed = true)
        val couponCommandPublisher = mockk<CouponCommandPublisher>(relaxed = true)
        val token = slot<String>()

        fun relayWithLease(lease: Duration, attempts: Int): RelayCouponCommandsService {
            every {
                couponOutboxRepository.claim(
                    limit = RelayCouponCommandsService.BATCH_SIZE,
                    now = now,
                    leaseUntil = now.plus(lease),
                    token = capture(token),
                )
            } returns
                listOf(
                    ClaimedCouponCommand(
                        id = 1,
                        orderId = 7,
                        usageId = "a_9",
                        command = CouponCommand.Confirm(discountAmount = 3_000),
                        attempts = attempts,
                    ),
                )
            return RelayCouponCommandsService(
                couponOutboxRepository = couponOutboxRepository,
                couponCommandPublisher = couponCommandPublisher,
                clock = Clock.fixed(now, ZoneOffset.UTC),
                relayPolicy = RelayPolicy(lease = lease),
                transactionTemplate = TransactionTemplate(mockk<PlatformTransactionManager>(relaxed = true)),
            )
        }

        beforeTest {
            clearAllMocks()
        }

        describe("결과 기한") {
            it("처음 보낸 명령은 임대만큼 결과를 기다린다") {
                relayWithLease(lease = Duration.ofSeconds(3), attempts = 0)()

                verify { couponOutboxRepository.awaitResult(1, token.captured, now.plusSeconds(3)) }
            }

            it("재시도가 쌓여 백오프가 임대보다 길어지면 백오프만큼 기다린다") {
                relayWithLease(lease = Duration.ofSeconds(3), attempts = 4)()

                verify { couponOutboxRepository.awaitResult(1, token.captured, now.plusSeconds(16)) }
            }
        }
    })
