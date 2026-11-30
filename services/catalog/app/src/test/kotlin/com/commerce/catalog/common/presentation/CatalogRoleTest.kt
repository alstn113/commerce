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
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext

class CatalogRoleTest {
    @Test
    fun `프로필을 주지 않으면 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        shouldRunEverything()
    }

    @Test
    fun `api와 worker 프로필을 함께 주면 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        shouldRunEverything("--spring.profiles.active=api,worker")
    }

    @Test
    fun `api 프로필이면 컨트롤러만 뜨고 스케줄러와 Kafka 소비자는 없다`() {
        runCatalog("--spring.profiles.active=api").use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `worker 프로필이면 스케줄러와 Kafka 소비자만 뜨고 컨트롤러는 없다`() {
        runCatalog("--spring.profiles.active=worker").use { context ->
            context.backgroundTypes() shouldContainAll BACKGROUNDS
            context.controllerTypes().shouldBeEmpty()
        }
    }

    private fun shouldRunEverything(vararg arguments: String) {
        runCatalog(*arguments).use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes() shouldContainAll BACKGROUNDS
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
