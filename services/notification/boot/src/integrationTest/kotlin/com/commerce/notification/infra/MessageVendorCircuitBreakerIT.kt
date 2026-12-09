package com.commerce.notification.infra

import com.commerce.notification.NotificationIntegrationTest
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.github.resilience4j.circuitbreaker.CircuitBreaker
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class MessageVendorCircuitBreakerIT : NotificationIntegrationTest() {
    private val messageVendorCircuitBreaker: CircuitBreaker
        get() {
            return circuitBreakerRegistry.circuitBreaker("message-vendor")
        }

    @Test
    fun `업체 실패가 쌓이면 회로가 열려 보내지 않고 시도 횟수도 올리지 않다가 반열림에서 보낸다`() {
        val orderIds = (1L..NOTIFICATIONS).toList()
        orderIds.forEach { orderId ->
            publish(orderId = orderId, payload = paidEvent(orderId = orderId, userId = orderId))
        }
        eventually {
            notificationAttempts().size shouldBe NOTIFICATIONS.toInt()
        }

        fakeMessageVendorClient.down = true
        dispatchNotificationsService()
        messageVendorCircuitBreaker.state shouldBe CircuitBreaker.State.OPEN
        notificationAttempts() shouldContainExactlyInAnyOrder listOf(1, 1, 1, 1, 1, 0)

        fakeMessageVendorClient.down = false
        repeat(ROUNDS_WHILE_OPEN) {
            TestClock.advance(Duration.ofMinutes(2))
            dispatchNotificationsService()
        }
        fakeMessageVendorClient.sent.size shouldBe 0
        notificationAttempts() shouldContainExactlyInAnyOrder listOf(1, 1, 1, 1, 1, 0)
        orderIds.forEach { orderId -> notificationStatus(orderId).single().second shouldBe "PENDING" }

        messageVendorCircuitBreaker.transitionToHalfOpenState()
        TestClock.advance(Duration.ofMinutes(2))
        dispatchNotificationsService()
        messageVendorCircuitBreaker.state shouldBe CircuitBreaker.State.CLOSED
        orderIds.forEach { orderId -> notificationStatus(orderId).single().second shouldBe "ACCEPTED" }
    }

    private fun notificationAttempts(): List<Int?> {
        return notificationDatabase
            .sql("SELECT attempts FROM notifications")
            .query(Int::class.java)
            .list()
    }

    companion object {
        const val NOTIFICATIONS = 6L
        const val ROUNDS_WHILE_OPEN = 5
    }
}
