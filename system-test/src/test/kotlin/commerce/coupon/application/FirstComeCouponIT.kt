package commerce.coupon.application

import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** 선착순 쿠폰(로드맵 2단계): Redis가 응모를 판정하고, Kafka를 거쳐 소비자가 DB에서 최종 발급합니다. */
class FirstComeCouponIT : AbstractIntegrationTest() {
    private fun enter(t: Long, u: Long) = coupon.post("/coupon-templates/$t/entries", mapOf("userId" to u))
    private fun entry(t: Long, u: Long) = coupon.get("/coupon-templates/$t/entries/$u").body["status"]
    private fun issuedCount(t: Long) = Env.couponDb.sql("SELECT COUNT(*) FROM user_coupons WHERE template_id = ?").param(t).query(Int::class.java).single()
    private fun statsCount(t: Long) = Env.couponDb.sql("SELECT issue_count FROM coupon_template_stats WHERE template_id = ?").param(t).query(Int::class.java).single()

    @Test
    fun `한도 3에 20명이 동시에 응모하면 3명만 접수되고 큐를 거쳐 정확히 3장 발급된다`() {
        val t = template(maxIssue = 3, firstCome = true)
        val res = concurrently(20) { i -> 100L + i to enter(t, 100L + i) }
        val won = res.filter { it.second.status == 202 }.map { it.first }
        won.size shouldBe 3
        res.filter { it.second.status != 202 }.map { it.second.body["code"] }.toSet() shouldBe setOf("SOLD_OUT")

        eventually { issuedCount(t) shouldBe 3 }
        statsCount(t) shouldBe 3
        won.map { entry(t, it) } shouldContainExactlyInAnyOrder List(3) { "ISSUED" }
        entry(t, res.first { it.second.status != 202 }.first) shouldBe "NONE"
    }

    @Test
    fun `같은 사람이 두 번 응모하면 두 번째는 이미 응모로 거절한다`() {
        val t = template(maxIssue = 10, firstCome = true)
        enter(t, 1).status shouldBe 202
        enter(t, 1).body["code"] shouldBe "ALREADY_ENTERED"
        eventually { issuedCount(t) shouldBe 1 }
    }

    @Test
    fun `선착순 쿠폰은 동기 발급으로 받을 수 없다`() {
        val t = template(maxIssue = 10, firstCome = true)
        issue(t, 1).body["code"] shouldBe "USE_FIRST_COME_ENTRY"
    }

    @Test
    fun `Redis가 값을 잃어 한도보다 많이 접수돼도 DB가 막아 한도만큼만 발급하고 나머지는 거절로 남긴다`() {
        val t = template(maxIssue = 2, firstCome = true)
        (1L..2L).forEach { enter(t, it).status shouldBe 202 }
        eventually { issuedCount(t) shouldBe 2 }
        // 장애 조치로 응모 기록·순번을 잃고 한도만 다시 열린 상황
        Env.redis.execInContainer("redis-cli", "DEL", "fc:$t:users", "fc:$t:count")
        (3L..4L).forEach { enter(t, it).status shouldBe 202 }
        eventually { entry(t, 3) shouldBe "REJECTED"; entry(t, 4) shouldBe "REJECTED" }
        issuedCount(t) shouldBe 2
        statsCount(t) shouldBe 2
    }
}
