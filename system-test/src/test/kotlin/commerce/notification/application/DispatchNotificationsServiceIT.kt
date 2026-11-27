package commerce.notification.application

import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

class DispatchNotificationsServiceIT : AbstractIntegrationTest() {

    @Test
    fun `업체 장애 중에도 받기는 계속하고 한도를 넘긴 알림은 DEAD로 옮긴다`() {
        val firstOrderId = orderOf(1, product(20_000) to 1)
        val secondOrderId = orderOf(2, product(20_000) to 1)
        pay(firstOrderId, 1)
        pay(secondOrderId, 2)
        fakeMessageSender.down = true
        relayOrderEventsService()
        eventually {
            (inbox(firstOrderId) + inbox(secondOrderId)).size shouldBe 2
        }

        repeat(4) {
            dispatchNotificationsService()
            TestClock.advance(Duration.ofMinutes(2))
        }
        notificationStatus(firstOrderId).single().second shouldBe "PENDING"

        fakeMessageSender.down = false
        fakeMessageSender.failNext.set(0)
        val notificationIds = Env.notificationDatabase.sql("SELECT id FROM notifications ORDER BY order_id")
            .query(Long::class.java)
            .list()
        Env.notificationDatabase.sql("UPDATE notifications SET next_attempt_at = '2100-01-01' WHERE id = ?")
            .param(notificationIds[1])
            .update()
        dispatchNotificationsService()
        notificationStatus(firstOrderId).single().second shouldBe "SENT"

        fakeMessageSender.down = true
        Env.notificationDatabase.sql("UPDATE notifications SET next_attempt_at = '2000-01-01' WHERE id = ?")
            .param(notificationIds[1])
            .update()
        dispatchNotificationsService()
        notificationStatus(secondOrderId).single().second shouldBe "DEAD"
    }
}
