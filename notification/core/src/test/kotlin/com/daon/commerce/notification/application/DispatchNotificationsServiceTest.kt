package com.daon.commerce.notification.application

import com.daon.commerce.notification.application.dto.PendingNotification
import com.daon.commerce.notification.application.port.MessageSenderPort
import com.daon.commerce.notification.application.port.NotificationRepository
import com.daon.commerce.notification.domain.NotificationStatus
import com.daon.commerce.notification.domain.RetryPolicy
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class DispatchNotificationsServiceTest :
    DescribeSpec({
        class MovingClock(var now: Instant) : Clock() {
            override fun instant(): Instant {
                return now
            }

            override fun getZone(): ZoneId {
                return ZoneOffset.UTC
            }

            override fun withZone(zone: ZoneId?): Clock {
                return this
            }
        }

        fun immediateTransactionTemplate(): TransactionTemplate {
            val transactionTemplate = mockk<TransactionTemplate>()
            every { transactionTemplate.execute(any<TransactionCallback<Any>>()) } answers {
                firstArg<TransactionCallback<Any>>().doInTransaction(mockk())
            }
            return transactionTemplate
        }

        describe("묶음 임대") {
            it("남은 임대가 발송 한 번보다 짧으면 멈춰, 다른 인스턴스가 다시 집은 행을 또 보내지 않는다") {
                val clock = MovingClock(Instant.parse("2026-11-26T00:00:00Z"))
                val notificationRepository = mockk<NotificationRepository>(relaxed = true)
                every {
                    notificationRepository.claim(limit = any(), now = any(), leaseUntil = any(), token = any())
                } returns (1L..5L).map { id ->
                    PendingNotification(id = id, userId = 1, message = "m", attempts = 0)
                }
                every { notificationRepository.markSent(id = any(), token = any(), now = any()) } returns true
                var sendCount = 0
                val slowMessageSenderPort = object : MessageSenderPort {
                    override fun send(
                        userId: Long,
                        message: String,
                        idempotencyKey: String,
                    ) {
                        sendCount++
                        clock.now = clock.now.plus(Duration.ofSeconds(10))
                    }
                }

                DispatchNotificationsService(
                    notificationRepository = notificationRepository,
                    messageSenderPort = slowMessageSenderPort,
                    clock = clock,
                    transactionTemplate = immediateTransactionTemplate(),
                    retryPolicy = RetryPolicy(maxAttempts = 5),
                )()

                sendCount shouldBe 3
            }
        }

        describe("늦은 알림") {
            it("사건 뒤 30분이 지나도록 못 보낸 알림은 보내지 않고 닫는다") {
                val now = Instant.parse("2026-11-26T01:00:00Z")
                val notificationRepository = mockk<NotificationRepository>(relaxed = true)
                every {
                    notificationRepository.claim(limit = any(), now = any(), leaseUntil = any(), token = any())
                } returns listOf(
                    PendingNotification(
                        id = 1,
                        userId = 1,
                        message = "늦음",
                        attempts = 3,
                        occurredAt = now.minus(Duration.ofMinutes(31)),
                    ),
                    PendingNotification(
                        id = 2,
                        userId = 1,
                        message = "제때",
                        attempts = 0,
                        occurredAt = now.minus(Duration.ofMinutes(1)),
                    ),
                )
                every { notificationRepository.markSent(id = any(), token = any(), now = any()) } returns true
                val sentMessages = mutableListOf<String>()
                val messageSenderPort = object : MessageSenderPort {
                    override fun send(
                        userId: Long,
                        message: String,
                        idempotencyKey: String,
                    ) {
                        sentMessages += message
                    }
                }

                DispatchNotificationsService(
                    notificationRepository = notificationRepository,
                    messageSenderPort = messageSenderPort,
                    clock = MovingClock(now),
                    transactionTemplate = immediateTransactionTemplate(),
                    retryPolicy = RetryPolicy(maxAttempts = 5),
                )()

                sentMessages shouldBe listOf("제때")
                verify {
                    notificationRepository.markFailed(
                        id = 1,
                        token = any(),
                        status = NotificationStatus.DEAD,
                        nextAttemptAt = any(),
                        error = "STALE",
                    )
                }
            }
        }
    })
