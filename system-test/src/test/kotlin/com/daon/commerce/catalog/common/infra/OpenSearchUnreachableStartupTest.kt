package com.daon.commerce.catalog.common.infra

import com.daon.commerce.catalog.CatalogApplication
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.builder.SpringApplicationBuilder

class OpenSearchUnreachableStartupTest {
    @Test
    fun `OpenSearch에 닿지 않아도 서비스가 뜬다`() {
        SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles("test")
            .run("--server.port=0", "--catalog.opensearch.uri=http://localhost:1", "--commerce.jobs-enabled=false")
            .use { context -> context.isRunning shouldBe true }
    }
}
