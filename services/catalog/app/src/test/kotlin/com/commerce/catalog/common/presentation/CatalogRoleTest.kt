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
import com.commerce.support.causes
import com.commerce.support.controllerTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.context.ConfigurableApplicationContext

class CatalogRoleTest {
    @Test
    fun `role을 주지 않으면 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        runCatalog().use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes() shouldContainAll BACKGROUNDS
        }
    }

    @Test
    fun `role이 api이면 컨트롤러만 뜨고 스케줄러와 Kafka 소비자는 없다`() {
        runCatalog("--commerce.role=api").use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role이 worker이면 스케줄러와 Kafka 소비자만 뜨고 컨트롤러는 없다`() {
        runCatalog("--commerce.role=worker").use { context ->
            context.backgroundTypes() shouldContainAll BACKGROUNDS
            context.controllerTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role 값을 잘못 쓰면 조용히 넘어가지 않고 기동에 실패한다`() {
        val failure = shouldThrow<Exception> { runCatalog("--commerce.role=wroker") }
        failure.causes().filterIsInstance<BindException>().first().name.toString() shouldBe "commerce.role"
    }

    private fun runCatalog(vararg arguments: String): ConfigurableApplicationContext {
        return runDefinitionsOnly(
            application = CatalogApplication::class.java,
            configName = "catalog",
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
