package commerce.coupon.firstcome.application

import commerce.coupon.config.FixedWindowLimiter
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.Env
import commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration

/** 대기열(로드맵 3단계): 줄 → 1초에 3명씩 입장권 → 입장권이 있어야 응모. Env가 입장 속도를 3으로 둡니다. */
class WaitingRoomIT : AbstractIntegrationTest() {
    private fun api(u: Long) = commerce.system.support.Http(u) { Env.couponUrl }
    private fun join(t: Long, u: Long) = api(u).post("/coupon-templates/$t/queue")
    private fun me(t: Long, u: Long) = api(u).get("/coupon-templates/$t/queue/me")
    private fun enter(t: Long, u: Long) = api(u).post("/coupon-templates/$t/entries")
    private fun admit() = Env.couponApp.getBean(AdmitWaitingRoomService::class.java).invoke()
    private fun nextSecond(t: Long) = Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:admit") // 1초 입장 잠금을 넘김

    @Test
    fun `대기열 이벤트는 입장권 없이 응모하면 403이고 줄 선 순서대로 1초에 3명씩 입장한다`() {
        val t = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        enter(t, 1).map["code"] shouldBe "NOT_ADMITTED"

        (1L..10L).forEach { join(t, it).map["rank"] shouldBe (it - 1).toInt() }
        join(t, 5).map["rank"] shouldBe 4 // 다시 서도 그 자리
        admit() shouldBe 3
        admit() shouldBe 0 // 같은 1초엔 한 번만(서버가 여러 대여도 속도가 곱해지지 않음)

        (1L..3L).forEach { me(t, it).map["status"] shouldBe "ADMITTED" }
        // 남은 시간은 Redis 시계 기준: 앱 시계(TestClock)는 하루 전 고정이라 앱 시계로 계산했다면 맞지 않음
        ((me(t, 1).map["passSeconds"] as Number).toInt() in 59..60) shouldBe true
        ((me(t, 1).map["passMs"] as Number).toLong() in 58_000L..60_000L) shouldBe true
        me(t, 4).map["rank"] shouldBe 0 // 앞 3명이 빠져 맨 앞
        enter(t, 4).map["code"] shouldBe "NOT_ADMITTED"
        enter(t, 1).status shouldBe 202
        enter(t, 1).map["code"] shouldBe "ALREADY_ENTERED"
        me(t, 1).map["status"] shouldBe "NONE" // 입장권은 한 번 쓰면 끝

        nextSecond(t); admit() shouldBe 3
        me(t, 4).map["status"] shouldBe "ADMITTED"
    }

    @Test
    fun `입장권은 시간이 지나면 무효라 응모할 수 없다`() {
        val t = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        join(t, 1); admit() shouldBe 1
        Env.redis.execInContainer("redis-cli", "HSET", "fc:{$t}:passes", "1", "1") // 입장권 만료(Redis 시계 기준이라 값을 과거로)
        enter(t, 1).map["code"] shouldBe "NOT_ADMITTED"
        me(t, 1).map["status"] shouldBe "NONE"
    }

    @Test
    fun `매진되면 줄 서기는 409이고 입장도 멈춘다`() {
        val t = template(maxIssue = 1, firstCome = true, waitingRoom = true)
        join(t, 1); join(t, 2); admit() shouldBe 1
        enter(t, 1).status shouldBe 202
        join(t, 3).map["code"] shouldBe "SOLD_OUT"
        nextSecond(t); admit() shouldBe 0
    }

    @Test
    fun `대기열 없는 선착순은 줄 서기 404이고 입장권 없이 응모된다`() {
        val t = template(maxIssue = 10, firstCome = true)
        join(t, 1).map["code"] shouldBe "NO_WAITING_ROOM"
        enter(t, 1).status shouldBe 202
    }

    @Test
    fun `순번 키를 잃어도 결과가 줄 맨 뒤에서 이어가고 당첨 기록을 잃으면 입장도 멈춘다`() {
        val t = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        (1L..3L).forEach { join(t, it) }
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:seq")
        join(t, 4).map["rank"] shouldBe 3
        admit() shouldBe 3; enter(t, 1).status shouldBe 202
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:entries") // 응모가 닫히는 상태: 입장권도 주지 않음
        nextSecond(t); admit() shouldBe 0
        join(t, 5).map["code"] shouldBe "QUEUE_RECOVERING" // 평상시 NONE(줄에 없음)과 구분되는 503
        me(t, 4).map["code"] shouldBe "QUEUE_RECOVERING"
    }

    @Test
    fun `순번 카운터만 잃어도 줄 서기·조회·입장이 모두 닫히고 복구되면 줄 순서가 그대로다`() {
        val t = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        (1L..3L).forEach { join(t, it) }
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:count")
        join(t, 4).status shouldBe 503
        me(t, 2).map["code"] shouldBe "QUEUE_RECOVERING"
        admit() shouldBe 0
        val job = Env.couponApp.getBean(RepublishFirstComeService::class.java)
        job(); TestClock.advance(Duration.ofSeconds(31)); job() // 복구 배치: 두 번 연속 깨져 있어야 다시 지음
        me(t, 2).map["rank"] shouldBe 1
    }

    @Test
    fun `입장권은 행사 종료를 넘지 않고 안 쓰면 필드째 만료된다`() {
        val t = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        join(t, 1)
        Env.redis.execInContainer("redis-cli", "PEXPIRE", "fc:{$t}:max", "5000") // 행사가 5초 뒤 끝난다고 침
        admit() shouldBe 1
        (me(t, 1).map["passSeconds"] as Number).toInt() shouldBe 5 // 60이 아니라 행사 끝까지(올림)
        val fieldTtl = Env.redis.execInContainer("redis-cli", "HPTTL", "fc:{$t}:passes", "FIELDS", "1", "1").stdout.trim().lines().last().toLong()
        (fieldTtl in 1..5000) shouldBe true
    }

    @Test
    fun `대기열 여부는 Redis를 잃고 복구해도 유지된다`() {
        val t = template(maxIssue = 10, firstCome = true, waitingRoom = true)
        Env.redis.execInContainer("redis-cli", "DEL", "fc:{$t}:max", "fc:{$t}:count")
        val job = Env.couponApp.getBean(RepublishFirstComeService::class.java)
        job(); TestClock.advance(Duration.ofSeconds(31)); job()
        enter(t, 1).map["code"] shouldBe "NOT_ADMITTED"
    }

    @Test
    fun `서버별 속도 제한은 1초에 정해진 수만 통과시키고 다음 1초에 다시 연다`() {
        var now = 10_000_000_000L
        val l = FixedWindowLimiter(2) { now }
        List(3) { l.tryAcquire() } shouldBe listOf(true, true, false)
        now += 1_000_000_000L
        l.tryAcquire() shouldBe true
    }

    @Test
    fun `서버별 속도 제한은 동시에 몰려도 한 창에 정확히 한도만 통과시킨다`() {
        val l = FixedWindowLimiter(500) { 10_000_000_000L } // 창 하나
        val pool = java.util.concurrent.Executors.newFixedThreadPool(16)
        val passed = java.util.concurrent.atomic.AtomicInteger()
        val start = java.util.concurrent.CountDownLatch(1)
        repeat(2000) { pool.submit { start.await(); if (l.tryAcquire()) passed.incrementAndGet() } }
        start.countDown(); pool.shutdown(); pool.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)
        passed.get() shouldBe 500
    }
}
