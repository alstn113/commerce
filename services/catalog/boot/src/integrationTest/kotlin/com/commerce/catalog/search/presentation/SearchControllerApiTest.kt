package com.commerce.catalog.search.presentation

import com.commerce.catalog.CatalogIntegrationTest
import com.commerce.support.HttpResult
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.Base64

class SearchControllerApiTest : CatalogIntegrationTest() {
    private fun get(query: String): HttpResult {
        return catalogApi.get("/api/v1/catalog/search?$query")
    }

    @Test
    fun `검색어 길이와 제어 문자와 size와 가격 범위와 정렬 값의 입력 상한을 넘으면 400이다`() {
        val tooLong = "가".repeat(101)

        listOf(
            "q=$tooLong",
            "q=ab\u0007cd",
            "q=abc&size=0",
            "q=abc&size=51",
            "q=abc&size=abc",
            "q=abc&minPrice=-1",
            "q=abc&maxPrice=10000000001",
            "q=abc&minPrice=500&maxPrice=100",
            "q=abc&sort=POPULAR",
            "q=abc&category=a b;drop",
            "q=abc&cursor=${"x".repeat(301)}",
        ).forEach { query ->
            val response = get(query)
            response.status shouldBe 400
            response.map["code"] shouldBe "BAD_REQUEST"
        }
    }

    @Test
    fun `해독할 수 없는 커서와 다른 질의의 커서는 INVALID_CURSOR 400이다`() {
        val garbage = get("q=abc&cursor=not-a-cursor")
        val shapeless = Base64.getUrlEncoder().withoutPadding().encodeToString("x".toByteArray())
        val wrongShape = get("q=abc&cursor=$shapeless")

        listOf(garbage, wrongShape).forEach { response ->
            response.status shouldBe 400
            response.map["code"] shouldBe "INVALID_CURSOR"
        }
    }

    @Test
    fun `from 같은 깊은 페이징 파라미터는 받지 않고 무시한다`() {
        val response = get("from=1000000&size=5")

        response.status shouldBe 200
        response.map["items"] shouldBe emptyList<Any>()
        response.map["source"] shouldBe "SEARCH"
    }

    @Test
    fun `상한 안의 값은 통과하고 검색어 앞뒤 공백은 지운다`() {
        deleteAllIndices()

        // 왜: 계약 검사기(atlassian)가 공백뿐인 쿼리 값을 "없음"으로 읽어 선택 매개변수도 required 위반으로 보므로 이 호출만 계약 확인에서 뺌
        val response = catalogApi
            .withoutContract()
            .get("/api/v1/catalog/search?q=  &size=50&minPrice=0&maxPrice=10000000000&sort=PRICE_DESC&category=cat-001")

        response.status shouldBe 200
        response.map["source"] shouldBe "DATABASE"
        response.map["notice"] shouldBe "QUERY_TOO_SHORT_FOR_FALLBACK"
    }
}
