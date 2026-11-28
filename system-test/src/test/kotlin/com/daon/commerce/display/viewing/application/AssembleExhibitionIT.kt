package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.domain.AssemblyFailure
import com.daon.commerce.display.viewing.domain.AssemblyOutcome
import com.daon.commerce.display.viewing.domain.AssemblyTrigger
import com.daon.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.daon.commerce.display.viewing.infra.redis.ExhibitionRedisKeys
import com.daon.commerce.system.support.AbstractDisplayTest
import com.daon.commerce.system.support.DisplayEnv
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.Http
import com.daon.commerce.system.support.SectionFixture
import com.daon.commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import org.springframework.data.redis.core.StringRedisTemplate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

class AssembleExhibitionIT : AbstractDisplayTest() {
    private val handler by lazy { bean(AssembleExhibitionHandler::class.java) }

    @Test
    fun `DB 편성과 order 응답으로 조립해 로컬과 Redis에 저장한다`() {
        orderStub.product(1)
        orderStub.product(2, purchasable = false)
        orderStub.product(3, status = "SUSPENDED")
        val exhibitionId = insertExhibition(listOf(SectionFixture(listOf(1, 2, 3, 4))), version = 3)

        val outcome = handler.assembleAndWait(exhibitionId, AssemblyTrigger.COLD, minVersion = 1)

        val snapshot = outcome.shouldBeInstanceOf<AssemblyOutcome.Ready>().snapshot
        snapshot.version shouldBe 3
        snapshot.sections.single().items.map { item -> item.productId to item.soldOut } shouldBe
            listOf(1L to false, 2L to true)
        snapshot.observedAt shouldBe TestClock.instant()
        bean(LocalExhibitionSnapshotCache::class.java).find(exhibitionId)?.version shouldBe 3
        bean(StringRedisTemplate::class.java).hasKey(ExhibitionRedisKeys.snapshot(exhibitionId)) shouldBe true
        orderStub.lookupRequests.single() shouldBe listOf(1L, 2L, 3L, 4L)
    }

    @Test
    fun `같은 지면을 동시에 200번 요청해도 order 조회는 한 번이다`() {
        orderStub.product(1)
        val exhibitionId = insertExhibition(listOf(SectionFixture(listOf(1))))
        orderStub.gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(WAITERS)
        val outcomes = (1..WAITERS).map {
            CompletableFuture.supplyAsync(
                { handler.assembleAndWait(exhibitionId, AssemblyTrigger.COLD, minVersion = 1) },
                pool,
            )
        }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        orderStub.gate?.countDown()

        val results = outcomes.map { future -> future.get() }
        pool.shutdown()

        results.all { outcome -> outcome is AssemblyOutcome.Ready } shouldBe true
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `다른 서버가 Redis에 올려 둔 값은 order를 부르지 않고 채택한다`() {
        orderStub.product(1)
        val exhibitionId = insertExhibition(listOf(SectionFixture(listOf(1))))
        handler.assembleAndWait(exhibitionId, AssemblyTrigger.COLD, minVersion = 1)
        bean(LocalExhibitionSnapshotCache::class.java).clear()
        orderStub.lookupRequests.clear()

        val outcome = handler.assembleAndWait(exhibitionId, AssemblyTrigger.COLD, minVersion = 1)

        outcome.shouldBeInstanceOf<AssemblyOutcome.Ready>()
        orderStub.lookupRequests.size shouldBe 0
        bean(LocalExhibitionSnapshotCache::class.java).find(exhibitionId)?.version shouldBe 1
    }

    @Test
    fun `order가 실패하면 저장하지 않고 상품 원본 실패로 알린다`() {
        orderStub.product(1)
        orderStub.status = 503
        orderStub.errorCode = "PRODUCT_READ_BUSY"
        val exhibitionId = insertExhibition(listOf(SectionFixture(listOf(1))))

        val outcome = handler.assembleAndWait(exhibitionId, AssemblyTrigger.COLD, minVersion = 1)

        outcome shouldBe AssemblyOutcome.Failed(AssemblyFailure.PRODUCTS_UNAVAILABLE)
        bean(LocalExhibitionSnapshotCache::class.java).find(exhibitionId) shouldBe null
        bean(StringRedisTemplate::class.java).hasKey(ExhibitionRedisKeys.snapshot(exhibitionId)) shouldBe false
    }

    @Test
    fun `조립 중에 편집이 커밋되면 같은 서버가 끝난 직후 새 버전을 따라잡아 그 응답이 새 버전이다`() {
        orderStub.product(1)
        orderStub.product(2)
        val exhibitionId = insertExhibition(listOf(SectionFixture(listOf(1))), version = 7)
        val server = DisplayEnv.startApp(TestClock, Env.url("display_db"), "--display.cache.assembly-deadline=10s")
        try {
            val api = Http { DisplayEnv.urlOf(server) }
            orderStub.holdFirstLookup = CountDownLatch(1)
            val firstResponse = inBackground { api.get("/display/exhibitions/$exhibitionId") }
            eventually { orderStub.lookupRequests.size shouldBe 1 }

            api
                .asAdmin()
                .put(
                    "/display/admin/exhibitions/$exhibitionId",
                    mapOf(
                        "expectedVersion" to 7,
                        "title" to "겨울 맞이 기획전",
                        "startAt" to PAGE_START_TEXT,
                        "endAt" to PAGE_END_TEXT,
                        "sections" to listOf(sectionBody(listOf(1, 2))),
                    ),
                ).map["version"] shouldBe 8
            orderStub.holdFirstLookup?.countDown()

            val response = firstResponse.get()
            response.status shouldBe 200
            response.map["version"] shouldBe 8
            response.map["stale"] shouldBe false
            orderStub.lookupRequests shouldBe listOf(listOf(1L), listOf(1L, 2L))
        } finally {
            DisplayEnv.stopApp(server)
        }
    }

    @Test
    fun `공개 중이 아닌 지면은 NotFound이고 order를 부르지 않는다`() {
        val exhibitionId = insertExhibition(listOf(SectionFixture(listOf(1))), status = "SUSPENDED")

        handler.assembleAndWait(exhibitionId, AssemblyTrigger.COLD, minVersion = 1) shouldBe AssemblyOutcome.NotFound
        orderStub.lookupRequests.size shouldBe 0
    }

    companion object {
        private const val WAITERS = 200
    }
}
