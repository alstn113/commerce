package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.config.FixedWindowLimiter
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.Http
import com.daon.commerce.system.support.HttpResult
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WaitingRoomIT : AbstractIntegrationTest() {
    private fun apiAs(userId: Long): Http {
        return couponApi.asUser(userId)
    }

    private fun join(
        templateId: Long,
        userId: Long,
    ): HttpResult {
        return apiAs(userId).post("/coupon-templates/$templateId/queue")
    }

    private fun myPosition(
        templateId: Long,
        userId: Long,
    ): HttpResult {
        return apiAs(userId).get("/coupon-templates/$templateId/queue/me")
    }

    private fun enter(
        templateId: Long,
        userId: Long,
    ): HttpResult {
        return apiAs(userId).post("/coupon-templates/$templateId/entries")
    }

    private fun admit(): Int {
        return Env.couponApp.getBean(AdmitWaitingRoomService::class.java).invoke()
    }

    private fun passAdmitLockOfThisSecond(templateId: Long) {
        redisCli("DEL", "coupon:first-come:{$templateId}:admit")
    }

    private fun redisCli(vararg arguments: String) {
        Env.redis.execInContainer("redis-cli", *arguments)
    }

    private fun recoverTwice() {
        val republishFirstComeService = Env.couponApp.getBean(RepublishFirstComeService::class.java)
        republishFirstComeService()
        TestClock.advance(Duration.ofSeconds(31))
        republishFirstComeService()
    }

    @Test
    fun `대기열 이벤트는 입장권 없이 응모하면 403이고 줄 선 순서대로 1초에 3명씩 입장한다`() {
        val templateId = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        enter(templateId, 1).map["code"] shouldBe "NOT_ADMITTED"

        (1L..10L).forEach { userId ->
            join(templateId, userId).map["rank"] shouldBe (userId - 1).toInt()
        }
        join(templateId, 5).map["rank"] shouldBe 4
        admit() shouldBe 3
        admit() shouldBe 0

        (1L..3L).forEach { userId ->
            myPosition(templateId, userId).map["status"] shouldBe "ADMITTED"
        }
        ((myPosition(templateId, 1).map["passSeconds"] as Number).toInt() in 59..60) shouldBe true
        ((myPosition(templateId, 1).map["passMs"] as Number).toLong() in 58_000L..60_000L) shouldBe true
        myPosition(templateId, 4).map["rank"] shouldBe 0
        enter(templateId, 4).map["code"] shouldBe "NOT_ADMITTED"
        enter(templateId, 1).status shouldBe 202
        enter(templateId, 1).map["code"] shouldBe "ALREADY_ENTERED"
        myPosition(templateId, 1).map["status"] shouldBe "NONE"

        passAdmitLockOfThisSecond(templateId)
        admit() shouldBe 3
        myPosition(templateId, 4).map["status"] shouldBe "ADMITTED"
    }

    @Test
    fun `입장권은 시간이 지나면 무효라 응모할 수 없다`() {
        val templateId = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        join(templateId, 1)
        admit() shouldBe 1
        redisCli("HSET", "coupon:first-come:{$templateId}:passes", "1", "1")
        enter(templateId, 1).map["code"] shouldBe "NOT_ADMITTED"
        myPosition(templateId, 1).map["status"] shouldBe "NONE"
    }

    @Test
    fun `매진되면 줄 서기는 409이고 입장도 멈춘다`() {
        val templateId = template(maxIssue = 1, firstCome = true, waitingRoom = true)
        join(templateId, 1)
        join(templateId, 2)
        admit() shouldBe 1
        enter(templateId, 1).status shouldBe 202
        join(templateId, 3).map["code"] shouldBe "SOLD_OUT"
        passAdmitLockOfThisSecond(templateId)
        admit() shouldBe 0
    }

    @Test
    fun `대기열 없는 선착순은 줄 서기 404이고 입장권 없이 응모된다`() {
        val templateId = template(maxIssue = 10, firstCome = true)
        join(templateId, 1).map["code"] shouldBe "NO_WAITING_ROOM"
        enter(templateId, 1).status shouldBe 202
    }

    @Test
    fun `순번 키를 잃어도 결과가 줄 맨 뒤에서 이어가고 당첨 기록을 잃으면 입장도 멈춘다`() {
        val templateId = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        (1L..3L).forEach { userId ->
            join(templateId, userId)
        }
        redisCli("DEL", "coupon:first-come:{$templateId}:seq")
        join(templateId, 4).map["rank"] shouldBe 3
        admit() shouldBe 3
        enter(templateId, 1).status shouldBe 202
        redisCli("DEL", "coupon:first-come:{$templateId}:entries")
        passAdmitLockOfThisSecond(templateId)
        admit() shouldBe 0
        join(templateId, 5).map["code"] shouldBe "QUEUE_RECOVERING"
        myPosition(templateId, 4).map["code"] shouldBe "QUEUE_RECOVERING"
    }

    @Test
    fun `순번 카운터만 잃어도 줄 서기·조회·입장이 모두 닫히고 복구되면 줄 순서가 그대로다`() {
        val templateId = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        (1L..3L).forEach { userId ->
            join(templateId, userId)
        }
        redisCli("DEL", "coupon:first-come:{$templateId}:count")
        join(templateId, 4).status shouldBe 503
        myPosition(templateId, 2).map["code"] shouldBe "QUEUE_RECOVERING"
        admit() shouldBe 0
        recoverTwice()
        myPosition(templateId, 2).map["rank"] shouldBe 1
    }

    @Test
    fun `입장권은 행사 종료를 넘지 않고 안 쓰면 필드째 만료된다`() {
        val templateId = template(maxIssue = 100, firstCome = true, waitingRoom = true)
        join(templateId, 1)
        redisCli("PEXPIRE", "coupon:first-come:{$templateId}:max", "5000")
        admit() shouldBe 1
        (myPosition(templateId, 1).map["passSeconds"] as Number).toInt() shouldBe 5
        val fieldTimeToLive =
            Env.redis
                .execInContainer("redis-cli", "HPTTL", "coupon:first-come:{$templateId}:passes", "FIELDS", "1", "1")
                .stdout
                .trim()
                .lines()
                .last()
                .toLong()
        (fieldTimeToLive in 1..5000) shouldBe true
    }

    @Test
    fun `대기열 여부는 Redis를 잃고 복구해도 유지된다`() {
        val templateId = template(maxIssue = 10, firstCome = true, waitingRoom = true)
        redisCli("DEL", "coupon:first-come:{$templateId}:max", "coupon:first-come:{$templateId}:count")
        recoverTwice()
        enter(templateId, 1).map["code"] shouldBe "NOT_ADMITTED"
    }

    @Test
    fun `서버별 속도 제한은 1초에 정해진 수만 통과시키고 다음 1초에 다시 연다`() {
        var nowNanos = 10_000_000_000L
        val limiter = FixedWindowLimiter(perSecond = 2, nowNanos = { nowNanos })
        List(3) { limiter.tryAcquire() } shouldBe listOf(true, true, false)
        nowNanos += 1_000_000_000L
        limiter.tryAcquire() shouldBe true
    }

    @Test
    fun `서버별 속도 제한은 동시에 몰려도 한 창에 정확히 한도만 통과시킨다`() {
        val limiter = FixedWindowLimiter(perSecond = 500, nowNanos = { 10_000_000_000L })
        val pool = Executors.newFixedThreadPool(16)
        val passedCount = AtomicInteger()
        val start = CountDownLatch(1)
        repeat(2000) {
            pool.submit {
                start.await()
                if (limiter.tryAcquire()) {
                    passedCount.incrementAndGet()
                }
            }
        }
        start.countDown()
        pool.shutdown()
        pool.awaitTermination(10, TimeUnit.SECONDS)
        passedCount.get() shouldBe 500
    }
}
