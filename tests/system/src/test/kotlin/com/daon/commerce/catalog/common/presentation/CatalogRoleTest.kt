package com.daon.commerce.catalog.common.presentation

import com.daon.commerce.catalog.CatalogApplication
import com.daon.commerce.catalog.config.SchedulingConfig
import com.daon.commerce.system.support.DefinitionOnlyContext
import com.daon.commerce.system.support.backgroundTypes
import com.daon.commerce.system.support.causes
import com.daon.commerce.system.support.controllerTypes
import com.daon.commerce.system.support.roleprobe.RoleProbeController
import com.daon.commerce.system.support.roleprobe.RoleProbeWorker
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.ApplicationContextFactory
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.context.ConfigurableApplicationContext

class CatalogRoleTest {
    @Test
    fun `role을 주지 않으면 컨트롤러와 스케줄러가 모두 뜬다`() {
        runCatalog().use { context ->
            context.controllerTypes() shouldContainAll listOf(RoleProbeController::class.java)
            context.backgroundTypes() shouldContainAll listOf(
                SchedulingConfig::class.java,
                RoleProbeWorker::class.java,
            )
        }
    }

    @Test
    fun `role이 api이면 컨트롤러만 뜨고 스케줄러는 없다`() {
        runCatalog("--commerce.role=api").use { context ->
            context.controllerTypes() shouldContainAll listOf(RoleProbeController::class.java)
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role이 worker이면 스케줄러만 뜨고 컨트롤러는 없다`() {
        runCatalog("--commerce.role=worker").use { context ->
            context.backgroundTypes() shouldContainAll listOf(
                SchedulingConfig::class.java,
                RoleProbeWorker::class.java,
            )
            context.controllerTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role 값을 잘못 쓰면 조용히 넘어가지 않고 기동에 실패한다`() {
        val failure = shouldThrow<Exception> { runCatalog("--commerce.role=wroker") }
        failure.causes().filterIsInstance<BindException>().first().name.toString() shouldBe "commerce.role"
    }

    private fun runCatalog(vararg arguments: String): ConfigurableApplicationContext {
        return SpringApplicationBuilder(
            CatalogApplication::class.java,
            RoleProbeController::class.java,
            RoleProbeWorker::class.java,
        ).properties("spring.config.name=catalog")
            .profiles("test")
            .contextFactory(ApplicationContextFactory { DefinitionOnlyContext() })
            .run("--server.port=0", *arguments)
    }
}
