package com.daon.commerce.catalog.common.infra

import com.daon.commerce.system.support.CatalogEnv
import com.daon.commerce.system.support.Http
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class OpenSearchNoriImageIT {
    private val openSearch = Http { CatalogEnv.opensearchUrl }

    @Test
    fun `nori 이미지로 복합명사가 분해된다`() {
        val response = openSearch.post(
            path = "/_analyze",
            body = mapOf(
                "tokenizer" to mapOf("type" to "nori_tokenizer", "decompound_mode" to "mixed"),
                "text" to "삼성전자",
            ),
        )

        response.status shouldBe 200
        val tokens = (response.map["tokens"] as List<*>).map { token -> (token as Map<*, *>)["token"] }
        tokens shouldContainExactly listOf("삼성전자", "삼성", "전자")
    }
}
