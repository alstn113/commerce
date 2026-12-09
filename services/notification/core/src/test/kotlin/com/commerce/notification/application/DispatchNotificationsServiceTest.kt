package com.commerce.notification.application

import com.commerce.notification.application.dto.PendingNotification
import com.commerce.notification.application.exception.MessageRejectedException
import com.commerce.notification.application.exception.MessageSendFailedException
import com.commerce.notification.domain.NotificationStatus
import com.commerce.notification.domain.RetryPolicy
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
                    PendingNotification(
                        id = id,
                        eventId = "event-$id",
                        userId = 1,
                        message = "m",
                        attempts = 0,
                        occurredAt = clock.now,
                    )
                }
                every { notificationRepository.startSending(any(), any(), any()) } returns true
                every { notificationRepository.markProviderAccepted(any(), any(), any(), any()) } returns true
                var sendCount = 0
                val slowMessageSender = object : MessageSender {
                    override fun send(userId: Long, message: String, idempotencyKey: String): String {
                        sendCount++
                        clock.now = clock.now.plus(Duration.ofSeconds(10))
                        return "id"
                    }
                }

                DispatchNotificationsService(
                    notificationRepository = notificationRepository,
                    messageSender = slowMessageSender,
                    clock = clock,
                    transactionTemplate = immediateTransactionTemplate(),
                    retryPolicy = RetryPolicy(maxAttempts = 5),
                    sendLimiter = NotificationSendLimiter { null },
                )()

                sendCount shouldBe 3
            }
        }

        describe("업체 거절과 요청 제한") {
            it("429는 대기 시간을 저장하고 영구 거절은 첫 시도에 닫는다") {
                val now = Instant.parse("2026-11-26T00:00:00Z")
                val notifications = mockk<NotificationRepository>(relaxed = true)
                every { notifications.claim(any(), any(), any(), any()) } returns listOf(
                    PendingNotification(1, "event-1", 37, "결제 완료", 0, now),
                    PendingNotification(2, "event-2", 37, "취소 완료", 0, now),
                )
                every { notifications.startSending(any(), any(), any()) } returns true
                val sender = mockk<MessageSender>()
                every { sender.send(37, "결제 완료", "event-1") } throws
                    MessageSendFailedException("HTTP_429", Duration.ofSeconds(17))
                every { sender.send(37, "취소 완료", "event-2") } throws
                    MessageRejectedException("SES_400")

                DispatchNotificationsService(
                    notificationRepository = notifications,
                    messageSender = sender,
                    clock = MovingClock(now),
                    transactionTemplate = immediateTransactionTemplate(),
                    retryPolicy = RetryPolicy(maxAttempts = 5),
                    sendLimiter = NotificationSendLimiter { null },
                )()

                verify {
                    notifications.markFailed(
                        1,
                        any(),
                        NotificationStatus.PENDING,
                        now.plusSeconds(17),
                        "HTTP_429",
                    )
                }
                verify { notifications.markFailed(2, any(), NotificationStatus.DEAD, any(), "SES_400") }
            }
        }

        describe("업체 공유 한도") {
            it("한도를 소진하면 발송 시작을 기록하지 않고 다음 시도만 예약한다") {
                val now = Instant.parse("2026-11-26T00:00:00Z")
                val notifications = mockk<NotificationRepository>(relaxed = true)
                val sender = mockk<MessageSender>()
                every { notifications.claim(any(), any(), any(), any()) } returns
                    listOf(PendingNotification(1, "event-1", 37, "결제 완료", 0, now))

                DispatchNotificationsService(
                    notificationRepository = notifications,
                    messageSender = sender,
                    clock = MovingClock(now),
                    transactionTemplate = immediateTransactionTemplate(),
                    retryPolicy = RetryPolicy(maxAttempts = 5),
                    sendLimiter = NotificationSendLimiter { Duration.ofMillis(250) },
                )()

                verify { notifications.postpone(1, any(), now.plusMillis(250)) }
                verify(exactly = 0) { notifications.startSending(any(), any(), any()) }
                verify(exactly = 0) { sender.send(any(), any(), any()) }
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
                        eventId = "event-1",
                        userId = 1,
                        message = "늦음",
                        attempts = 3,
                        occurredAt = now.minus(Duration.ofMinutes(31)),
                    ),
                    PendingNotification(
                        id = 2,
                        eventId = "event-2",
                        userId = 1,
                        message = "제때",
                        attempts = 0,
                        occurredAt = now.minus(Duration.ofMinutes(1)),
                    ),
                )
                every { notificationRepository.startSending(any(), any(), any()) } returns true
                every { notificationRepository.markProviderAccepted(any(), any(), any(), any()) } returns true
                val sentMessages = mutableListOf<String>()
                val messageSender = object : MessageSender {
                    override fun send(userId: Long, message: String, idempotencyKey: String): String {
                        sentMessages += message
                        return "id"
                    }
                }

                DispatchNotificationsService(
                    notificationRepository = notificationRepository,
                    messageSender = messageSender,
                    clock = MovingClock(now),
                    transactionTemplate = immediateTransactionTemplate(),
                    retryPolicy = RetryPolicy(maxAttempts = 5),
                    sendLimiter = NotificationSendLimiter { null },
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
