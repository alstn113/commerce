package com.commerce.catalog

import com.commerce.support.ApiContract
import com.commerce.support.runDefinitionsOnly
import org.junit.jupiter.api.Test

class RouteContractTest {
    @Test
    fun `컨트롤러의 경로와 메서드는 OpenAPI 계약과 같다`() {
        runDefinitionsOnly(CatalogApplication::class.java).use { context ->
            ApiContract.of("catalog").verifyRoutes(context)
        }
    }
}
