package commerce.coupon.firstcome.application

import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** 선착순 쿠폰(로드맵 2단계): Redis가 응모를 판정하고, Kafka를 거쳐 소비자가 DB에서 최종 발급합니다. */
class FirstComeCouponIT : AbstractIntegrationTest() {
    private fun api(u: Long) = commerce.system.support.Http(u) { Env.couponUrl } // 게이트웨이가 붙이는 X-User-Id
    private fun enter(t: Long, u: Long) = api(u).post("/coupon-templates/$t/entries")
    private fun entry(t: Long, u: Long) = api(u).get("/coupon-templates/$t/entries/me").map["status"]
    private fun issuedCount(t: Long) = Env.couponDb.sql("SELECT COUNT(*) FROM user_coupons WHERE template_id = ?").param(t).query(Int::class.java).single()
    /** 복구 배치 두 번: 처음 본 망가짐은 기다리고(진행 중 접수가 끝나게, 그동안 닫힘), 그다음 회차에 재구축 */
    private fun recover(t: Long) {
        val job = Env.couponApp.getBean(RepublishFirstComeService::class.java)
        job()
        enter(t, 999).map["code"] shouldBe "NOT_FIRST_COME" // 첫 회차엔 아직 닫힘
        commerce.system.support.TestClock.advance(java.time.Duration.ofSeconds(31)); job()
    }
    private fun statsCount(t: Long) = Env.couponDb.sql("SELECT issue_count FROM coupon_template_stats WHERE template_id = ?").param(t).query(Int::class.java).single()

    @Test
    fun `한도 3에 20명이 동시에 응모하면 3명만 접수되고 큐를 거쳐 정확히 3장 발급된다`() {
        val t = template(maxIssue = 3, firstCome = true)
        val res = concurrently(20) { i -> 100L + i to enter(t, 100L + i) }
        val won = res.filter { it.second.status == 202 }.map { it.first }
        won.size shouldBe 3
        res.filter { it.second.status != 202 }.map { it.second.map["code"] }.toSet() shouldBe setOf("SOLD_OUT")

        eventually { issuedCount(t) shouldBe 3 }
        statsCount(t) shouldBe 3
        won.map { entry(t, it) } shouldContainExactlyInAnyOrder List(3) { "ISSUED" }
        entry(t, res.first { it.second.status != 202 }.first) shouldBe "NONE"
    }

    @Test
    fun `같은 사람이 두 번 응모하면 두 번째는 이미 응모로 거절한다`() {
        val t = template(maxIssue = 10, firstCome = true)
        enter(t, 1).status shouldBe 202
        enter(t, 1).map["code"] shouldBe "ALREADY_ENTERED"
        eventually { issuedCount(t) shouldBe 1 }
    }

    @Test
    fun `선착순 쿠폰은 동기 발급으로 받을 수 없다`() {
        val t = template(maxIssue = 10, firstCome = true)
        issue(t, 1).body["code"] shouldBe "USE_FIRST_COME_ENTRY"
    }

    @Test
    fun `Redis 장애 조치로 순번이 예전 값으로 돌아가 한도보다 많이 접수돼도 DB가 막아 한도만큼만 발급하고 나머지는 거절로 남긴다`() {
        val t = template(maxIssue = 2, firstCome = true)
        (1L..2L).forEach { enter(t, it).status shouldBe 202 }
        eventually { issuedCount(t) shouldBe 2 }
        // 장애 조치로 복제 지연분을 잃어 순번이 예전 값(0)으로, 당첨 기록도 비게 된 상황(키는 있음)
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:entries")
        Env.redis.execInContainer("redis-cli", "SET", "fc:{$t}:count", "0")
        (3L..4L).forEach { enter(t, it).status shouldBe 202 }
        eventually { entry(t, 3) shouldBe "REJECTED"; entry(t, 4) shouldBe "REJECTED" }
        issuedCount(t) shouldBe 2
        statsCount(t) shouldBe 2
    }

    @Test
    fun `접수됐는데 큐에 못 들어간 응모는 재발행 배치가 DB 접수 기록에서 다시 보내 발급한다`() {
        val t = template(maxIssue = 5, firstCome = true)
        // 판정·접수 기록까지 됐는데 큐에 넣기 전에 서버가 죽은 상황(Redis 당첨 기록은 장애 조치로 잃었다고 쳐도 됨)
        val old = java.sql.Timestamp.from(commerce.system.support.TestClock.instant().minusSeconds(120))
        Env.couponDb.sql("INSERT INTO first_come_entries(template_id, user_id, status, accepted_at, next_attempt_at) VALUES (?, 9, 'ACCEPTED', ?, ?)")
            .params(t, old, old).update()
        entry(t, 9) shouldBe "PENDING"
        Env.couponApp.getBean(RepublishFirstComeService::class.java)() shouldBe 1
        eventually { entry(t, 9) shouldBe "ISSUED" }
        Env.couponApp.getBean(RepublishFirstComeService::class.java)() shouldBe 0 // 결과가 생겼고, 아니어도 다음 시도는 뒤로 밀림
    }

    @Test
    fun `Redis에 이벤트가 안 열렸으면 복구 배치가 DB 기준으로 다시 연다`() {
        val t = template(maxIssue = 5, firstCome = true)
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:max") // 템플릿 생성 뒤 Redis 열기가 실패한 상황
        enter(t, 1).map["code"] shouldBe "NOT_FIRST_COME"
        recover(t)
        enter(t, 1).status shouldBe 202
    }

    @Test
    fun `한 번 발급된 결과는 늦게 온 중복 처리가 거절로 덮지 않는다`() {
        val repo = Env.couponApp.getBean(FirstComeEntryRepository::class.java)
        val now = commerce.system.support.TestClock.instant()
        repo.decide(1, 1, "ISSUED", 77, now)
        repo.decide(1, 1, "REJECTED", null, now)
        repo.find(1, 1) shouldBe FirstComeResult("ISSUED", 77)
    }

    @Test
    fun `남의 명의로는 응모할 수 없다(사용자 헤더 없으면 400)`() {
        val t = template(maxIssue = 5, firstCome = true)
        commerce.system.support.Http { Env.couponUrl }.post("/coupon-templates/$t/entries", mapOf("userId" to 1)).status shouldBe 400
    }

    @Test
    fun `Redis를 통째로 잃어도 DB 기준으로 다시 열어 한도를 넘는 접수를 받지 않는다`() {
        val t = template(maxIssue = 2, firstCome = true)
        (1L..2L).forEach { enter(t, it).status shouldBe 202 }
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:max", "fc:{$t}:entries", "fc:{$t}:count") // 장애 조치로 전부 잃음
        recover(t) // DB의 접수·발급 2명으로 순번·당첨 기록을 채워 다시 엶(진행 중 접수를 기다린 뒤)
        enter(t, 3).map["code"] shouldBe "SOLD_OUT" // 순번이 0부터였다면 202 뒤 거절이 났을 것
        enter(t, 1).map["code"] shouldBe "ALREADY_ENTERED"
    }

    @Test
    fun `Redis엔 당첨인데 DB 접수가 없으면 같은 사람의 재시도로 이어서 접수한다`() {
        val t = template(maxIssue = 5, firstCome = true)
        // 판정 직후 DB 기록 전에 서버가 죽은 상황
        Env.redis.execInContainer("redis-cli", "HSET", "fc:{$t}:entries", "8", "0")
        Env.redis.execInContainer("redis-cli", "INCR", "fc:{$t}:count")
        entry(t, 8) shouldBe "NONE"
        enter(t, 8).status shouldBe 202
        eventually { entry(t, 8) shouldBe "ISSUED" }
    }

    @Test
    fun `순번 키만 잃으면 0부터 세지 않고 닫았다가 복구 배치가 DB 기준으로 다시 연다`() {
        val t = template(maxIssue = 1, firstCome = true)
        enter(t, 1).status shouldBe 202
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:count")
        enter(t, 2).map["code"] shouldBe "NOT_FIRST_COME" // 닫힘(0부터 셌다면 202)
        recover(t)
        enter(t, 2).map["code"] shouldBe "SOLD_OUT"
    }

    @Test
    fun `당첨 기록 해시도 이벤트와 같은 시각에 만료된다`() {
        val t = template(maxIssue = 5, firstCome = true)
        enter(t, 1).status shouldBe 202
        fun expireAt(k: String) = Env.redis.execInContainer("redis-cli", "PEXPIRETIME", k).stdout.trim().toLong()
        (expireAt("fc:{$t}:entries") > 0) shouldBe true
        expireAt("fc:{$t}:entries") shouldBe expireAt("fc:{$t}:max")
    }

    @Test
    fun `당첨 기록만 잃으면 닫았다가 복구 배치가 DB 기준으로 다시 연다`() {
        val t = template(maxIssue = 2, firstCome = true)
        enter(t, 1).status shouldBe 202
        eventually { entry(t, 1) shouldBe "ISSUED" }
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:entries")
        enter(t, 1).map["code"] shouldBe "NOT_FIRST_COME" // 닫힘(열려 있었다면 1번이 또 202, 2번은 매진 오판)
        recover(t)
        enter(t, 1).map["code"] shouldBe "ALREADY_ENTERED"
        enter(t, 2).status shouldBe 202 // 남은 한 자리
    }
}
