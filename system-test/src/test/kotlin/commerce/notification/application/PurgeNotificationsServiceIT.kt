package commerce.notification.application

import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import commerce.system.support.TestClock
import commerce.system.support.ts
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

/** 수신함은 Kafka 재전달 기간보다 길게, 끝난 알림은 목록에 보이는 기간만. */
class PurgeNotificationsServiceIT : AbstractIntegrationTest() {
    private val nd = Env.notificationDb
    private fun count(sql: String) = nd.sql(sql).query(Int::class.java).single()

    private fun row(daysAgo: Long, status: String) {
        val at = TestClock.instant().minus(Duration.ofDays(daysAgo)).ts()
        val id = UUID.randomUUID().toString()
        nd.sql("INSERT INTO inbox(event_id, order_id, type, occurred_at, received_at) VALUES (?, 1, 'ORDER_PAID', ?, ?)").params(id, at, at).update()
        nd.sql("""INSERT INTO notifications(event_id, user_id, order_id, type, message, status, next_attempt_at)
                  VALUES (?, 1, 1, 'ORDER_PAID', 'm', ?, ?)""").params(id, status, at).update()
    }

    @Test
    fun `오래된 수신함과 끝난 알림만 지우고 보낼 알림은 남긴다`() {
        row(100, "SENT")    // 둘 다 지움
        row(100, "PENDING") // 수신함만 지움(보낼 알림은 남김)
        row(20, "DEAD")     // 수신함만 지움(14일 지남), 알림은 90일 전이라 남김
        row(1, "SENT")      // 둘 다 남김

        Env.notificationApp.getBean(PurgeNotificationsService::class.java)()

        count("SELECT COUNT(*) FROM inbox") shouldBe 1
        nd.sql("SELECT status FROM notifications ORDER BY id").query(String::class.java).list() shouldBe listOf("PENDING", "DEAD", "SENT")
    }
}
