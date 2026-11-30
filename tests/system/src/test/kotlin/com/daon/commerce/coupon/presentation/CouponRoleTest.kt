package com.daon.commerce.coupon.presentation

import com.daon.commerce.coupon.CouponApplication
import com.daon.commerce.coupon.firstcome.presentation.api.FirstComeController
import com.daon.commerce.coupon.firstcome.presentation.consumer.FirstComeIssueListener
import com.daon.commerce.coupon.firstcome.presentation.scheduler.FirstComeScheduler
import com.daon.commerce.coupon.usage.presentation.api.UsageController
import com.daon.commerce.coupon.usage.presentation.consumer.UsageCommandListener
import com.daon.commerce.coupon.usage.presentation.scheduler.UsageScheduler
import com.daon.commerce.system.support.backgroundTypes
import com.daon.commerce.system.support.causes
import com.daon.commerce.system.support.controllerTypes
import com.daon.commerce.system.support.runDefinitionsOnly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.context.ConfigurableApplicationContext

class CouponRoleTest {
    @Test
    fun `role을 주지 않으면 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        runCoupon().use { context ->
            context.controllerTypes() shouldContainAll listOf(
                UsageController::class.java,
                FirstComeController::class.java,
            )
            context.backgroundTypes() shouldContainAll listOf(
                UsageScheduler::class.java,
                FirstComeScheduler::class.java,
                FirstComeIssueListener::class.java,
                UsageCommandListener::class.java,
            )
        }
    }

    @Test
    fun `role이 api이면 컨트롤러만 뜨고 스케줄러와 Kafka 소비자는 없다`() {
        runCoupon("--commerce.role=api").use { context ->
            context.controllerTypes() shouldContainAll listOf(
                UsageController::class.java,
                FirstComeController::class.java,
            )
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role이 worker이면 스케줄러와 Kafka 소비자만 뜨고 컨트롤러는 없다`() {
        runCoupon("--commerce.role=worker").use { context ->
            context.backgroundTypes() shouldContainAll listOf(
                UsageScheduler::class.java,
                FirstComeScheduler::class.java,
                FirstComeIssueListener::class.java,
                UsageCommandListener::class.java,
            )
            context.controllerTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role 값을 잘못 쓰면 조용히 넘어가지 않고 기동에 실패한다`() {
        val failure = shouldThrow<Exception> { runCoupon("--commerce.role=wroker") }
        failure.causes().filterIsInstance<BindException>().first().name.toString() shouldBe "commerce.role"
    }

    private fun runCoupon(vararg arguments: String): ConfigurableApplicationContext {
        return runDefinitionsOnly(
            application = CouponApplication::class.java,
            configName = "coupon",
            arguments = arguments,
        )
    }
}
