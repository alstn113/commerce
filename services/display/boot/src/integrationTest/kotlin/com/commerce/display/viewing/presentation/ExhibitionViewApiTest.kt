package com.commerce.display.viewing.presentation

import com.commerce.display.DisplayEnv
import com.commerce.display.DisplayIntegrationTest
import com.commerce.display.SectionFixture
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch

class ExhibitionViewApiTest : DisplayIntegrationTest() {
    @Test
    fun `익명으로 공개 중 지면을 읽고 필드와 Cache-Control을 낸다`() {
        orderStub.product(1)
        orderStub.product(2, purchasable = false)
        val id = insertExhibition(listOf(SectionFixture(listOf(1, 2, 3))), version = 4)

        val response = rawGet(id)

        response.status shouldBe 200
        val body = response.body as Map<*, *>
        body["exhibitionId"] shouldBe id.toInt()
        body["version"] shouldBe 4
        body["stale"] shouldBe false
        body["asOf"] shouldBe TestClock.instant().toString()
        val items = ((body["sections"] as List<*>).single() as Map<*, *>)["items"] as List<*>
        items.map { item -> (item as Map<*, *>)["productId"] } shouldBe listOf(1, 2)
        items.map { item -> (item as Map<*, *>)["soldOut"] } shouldBe listOf(false, true)
        (items.first() as Map<*, *>)["name"] shouldBe "상품 1"
        response.cacheControl shouldContain "max-age=3"
    }

    @Test
    fun `공개 중이 아니거나 없거나 창 밖이면 404이고 no-store다`() {
        orderStub.product(1)
        val now = TestClock.instant()
        val draft = insertExhibition(listOf(SectionFixture(listOf(1))), status = "DRAFT")
        val suspended = insertExhibition(listOf(SectionFixture(listOf(1))), status = "SUSPENDED")
        val notYet = insertExhibition(
            listOf(SectionFixture(listOf(1), startAt = now.plusSeconds(3_600), endAt = now.plusSeconds(7_200))),
            startAt = now.plusSeconds(3_600),
            endAt = now.plusSeconds(7_200),
        )
        val ended = insertExhibition(
            listOf(SectionFixture(listOf(1), startAt = now.minusSeconds(7_200), endAt = now.minusSeconds(3_600))),
            startAt = now.minusSeconds(7_200),
            endAt = now.minusSeconds(3_600),
        )

        listOf(draft, suspended, notYet, ended, MISSING_ID).forEach { id ->
            val response = rawGet(id)
            response.status shouldBe 404
            (response.body as Map<*, *>)["code"] shouldBe "EXHIBITION_NOT_FOUND"
            response.cacheControl shouldBe "no-store"
        }
    }

    @Test
    fun `시작 정각은 포함하고 종료 정각은 제외한다`() {
        orderStub.product(1)
        val now = TestClock.instant()
        val startsNow = windowed(startAt = now, endAt = now.plusSeconds(3_600))
        val startsLater = windowed(startAt = now.plusMillis(1), endAt = now.plusSeconds(3_600))
        val endsNow = windowed(startAt = now.minusSeconds(3_600), endAt = now)
        val endsLater = windowed(startAt = now.minusSeconds(3_600), endAt = now.plusMillis(1))

        displayApi.get("/api/v1/display/exhibitions/$startsNow").status shouldBe 200
        displayApi.get("/api/v1/display/exhibitions/$startsLater").status shouldBe 404
        displayApi.get("/api/v1/display/exhibitions/$endsNow").status shouldBe 404
        displayApi.get("/api/v1/display/exhibitions/$endsLater").status shouldBe 200
    }

    @Test
    fun `구좌 창은 요청 시각으로 거르고 모두 닫히면 sections가 빈 200이다`() {
        orderStub.product(1)
        orderStub.product(2)
        val now = TestClock.instant()
        val id = insertExhibition(
            listOf(
                SectionFixture(
                    productIds = listOf(1),
                    title = "끝난 구좌",
                    startAt = now.minusSeconds(7_200),
                    endAt = now.minusSeconds(3_600),
                ),
                SectionFixture(
                    productIds = listOf(2),
                    title = "열린 구좌",
                    startAt = now.minusSeconds(60),
                    endAt = now.plusSeconds(3_600),
                ),
            ),
            startAt = now.minusSeconds(7_200),
            endAt = now.plusSeconds(7_200),
        )

        val open = displayApi.get("/api/v1/display/exhibitions/$id")
        TestClock.advance(Duration.ofSeconds(4_000))
        val allClosed = displayApi.get("/api/v1/display/exhibitions/$id")

        (open.map["sections"] as List<*>).map { section -> (section as Map<*, *>)["title"] } shouldBe listOf("열린 구좌")
        allClosed.status shouldBe 200
        (allClosed.map["sections"] as List<*>).shouldBeEmpty()
    }

    @Test
    fun `노출을 늘린 편집 직후 새 값이 아직 없으면 이전 카드를 stale로 주고 만들어지면 바뀐다`() {
        orderStub.product(1)
        orderStub.product(2)
        val id = publishedWith(listOf(1))
        displayApi.get("/api/v1/display/exhibitions/$id").map["stale"] shouldBe false
        orderStub.holdFirstLookup = CountDownLatch(1)
        orderStub.lookupRequests.clear()

        replace(id, 3, listOf(sectionBody(listOf(1, 2))))
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        eventually {
            val during = displayApi.get("/api/v1/display/exhibitions/$id")
            during.status shouldBe 200
            during.map["stale"] shouldBe true
            during.map["version"] shouldBe 3
        }
        orderStub.holdFirstLookup?.countDown()

        eventually {
            val after = displayApi.get("/api/v1/display/exhibitions/$id")
            after.map["version"] shouldBe 4
            after.map["stale"] shouldBe false
        }
    }

    @Test
    fun `노출을 늘린 편집 뒤 order가 죽어 있어도 이전 카드를 카드 기한까지 stale로 준다`() {
        orderStub.product(1)
        val id = publishedWith(listOf(1))
        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        orderStub.status = 503

        replace(id, 3, listOf(sectionBody(listOf(1, 2))))

        eventually {
            val response = displayApi.get("/api/v1/display/exhibitions/$id")
            response.status shouldBe 200
            response.map["stale"] shouldBe true
        }
    }

    @Test
    fun `노출을 줄인 편집 뒤에는 order가 죽어 있으면 이전 카드를 내지 않고 503이다`() {
        orderStub.product(1)
        orderStub.product(2)
        val id = publishedWith(listOf(1, 2))
        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        orderStub.status = 503

        replace(id, 3, listOf(sectionBody(listOf(1))))

        eventually {
            val response = rawGet(id)
            response.status shouldBe 503
            (response.body as Map<*, *>)["code"] shouldBe "EXHIBITION_UNAVAILABLE"
            response.cacheControl shouldBe "no-store"
        }
    }

    @Test
    fun `품절 관측이 60초를 넘으면 soldOut이 null이고 카드가 120초를 넘으면 503이다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))))
        displayApi.get("/api/v1/display/exhibitions/$id").status shouldBe 200
        orderStub.status = 503

        TestClock.advance(Duration.ofSeconds(61))
        val staleSoldOut = displayApi.get("/api/v1/display/exhibitions/$id")
        TestClock.advance(Duration.ofSeconds(60))
        val tooOld = rawGet(id)

        staleSoldOut.status shouldBe 200
        val items = ((staleSoldOut.map["sections"] as List<*>).single() as Map<*, *>)["items"] as List<*>
        (items.single() as Map<*, *>)["soldOut"] shouldBe null
        tooOld.status shouldBe 503
        (tooOld.body as Map<*, *>)["code"] shouldBe "EXHIBITION_UNAVAILABLE"
        tooOld.cacheControl shouldBe "no-store"
    }

    @Test
    fun `같은 지면을 동시에 200번 읽어도 order 조회는 한 번이다`() {
        orderStub.product(1)
        val id = insertExhibition(listOf(SectionFixture(listOf(1))))
        orderStub.holdFirstLookup = CountDownLatch(1)

        val responses = (1..WAITERS).map { inBackground { displayApi.get("/api/v1/display/exhibitions/$id") } }
        eventually { orderStub.lookupRequests.size shouldBe 1 }
        orderStub.holdFirstLookup?.countDown()

        responses.map { future -> future.get().status }.distinct() shouldBe listOf(200)
        orderStub.lookupRequests.size shouldBe 1
    }

    @Test
    fun `서버 시계가 1초 어긋나도 열리는 순간만 갈리고 카드는 같다`() {
        orderStub.product(1)
        val opensAt = TestClock.instant().plusMillis(500)
        val id = windowed(startAt = opensAt, endAt = opensAt.plusSeconds(3_600))

        val behind = displayApi.get("/api/v1/display/exhibitions/$id")
        val ahead = secondDisplayApi.get("/api/v1/display/exhibitions/$id")
        TestClock.advance(Duration.ofMillis(500))
        val opened = displayApi.get("/api/v1/display/exhibitions/$id")

        behind.status shouldBe 404
        ahead.status shouldBe 200
        opened.status shouldBe 200
        opened.map["version"] shouldBe ahead.map["version"]
        opened.map["sections"] shouldBe ahead.map["sections"]
    }

    private fun publishedWith(productIds: List<Long>): Long {
        val id = createDraft()
        replace(id, 1, listOf(sectionBody(productIds)))
        publish(id, 2)
        return id
    }

    private fun windowed(startAt: Instant, endAt: Instant): Long {
        return insertExhibition(
            sections = listOf(SectionFixture(listOf(1), startAt = startAt, endAt = endAt)),
            startAt = startAt,
            endAt = endAt,
        )
    }

    private fun rawGet(exhibitionId: Long): RawResponse {
        val request = HttpRequest
            .newBuilder(URI.create("${DisplayEnv.url}/api/v1/display/exhibitions/$exhibitionId"))
            .GET()
            .build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        return RawResponse(
            status = response.statusCode(),
            body = jacksonObjectMapper().readValue(response.body(), Any::class.java),
            cacheControl = response.headers().firstValue("Cache-Control").orElse(""),
        )
    }

    data class RawResponse(val status: Int, val body: Any?, val cacheControl: String)

    companion object {
        private const val WAITERS = 200
        private const val MISSING_ID = 99_999L
    }
}
