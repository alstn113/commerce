package com.commerce.catalog.common.presentation

import com.commerce.catalog.CatalogApplication
import com.commerce.catalog.config.SchedulingConfig
import com.commerce.catalog.indexing.presentation.consumer.ProductEventListener
import com.commerce.catalog.indexing.presentation.scheduler.BootstrapReindexScheduler
import com.commerce.catalog.ranking.presentation.api.PopularProductsController
import com.commerce.catalog.ranking.presentation.consumer.OrderEventListener
import com.commerce.catalog.ranking.presentation.scheduler.RebuildRankingScheduler
import com.commerce.catalog.ranking.presentation.scheduler.RefreshPopularSnapshotScheduler
import com.commerce.catalog.search.presentation.api.SearchController
import com.commerce.support.backgroundTypes
import com.commerce.support.controllerTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext

class CatalogRoleTest {
    @Test
    fun `한 실행 모듈에서 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        runCatalog().use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes() shouldContainAll BACKGROUNDS
        }
    }

    @Test
    fun `jobs-enabled가 false이면 스케줄링 설정이 뜨지 않아 스케줄러가 있어도 돌지 않는다`() {
        runCatalog("--commerce.jobs-enabled=false").use { context ->
            context.backgroundTypes() shouldNotContain SchedulingConfig::class.java
        }
    }

    private fun runCatalog(vararg arguments: String): ConfigurableApplicationContext {
        return runDefinitionsOnly(
            application = CatalogApplication::class.java,
            arguments = arguments,
        )
    }

    companion object {
        private val CONTROLLERS = listOf(SearchController::class.java, PopularProductsController::class.java)
        private val BACKGROUNDS = listOf(
            SchedulingConfig::class.java,
            RebuildRankingScheduler::class.java,
            RefreshPopularSnapshotScheduler::class.java,
            BootstrapReindexScheduler::class.java,
            ProductEventListener::class.java,
            OrderEventListener::class.java,
        )
    }
}
