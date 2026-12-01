package com.commerce.coupon.presentation

import com.commerce.coupon.CouponApplication
import com.commerce.coupon.firstcome.presentation.api.FirstComeController
import com.commerce.coupon.firstcome.presentation.consumer.FirstComeIssueListener
import com.commerce.coupon.firstcome.presentation.scheduler.FirstComeScheduler
import com.commerce.coupon.usage.presentation.api.UsageController
import com.commerce.coupon.usage.presentation.consumer.UsageCommandListener
import com.commerce.coupon.usage.presentation.scheduler.UsageScheduler
import com.commerce.support.backgroundTypes
import com.commerce.support.controllerTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.scheduling.config.TaskManagementConfigUtils

class CouponRoleTest {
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
        runCoupon("--spring.profiles.active=api").use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `worker 프로필이면 스케줄러와 Kafka 소비자만 뜨고 컨트롤러는 없다`() {
        runCoupon("--spring.profiles.active=worker").use { context ->
            context.backgroundTypes() shouldContainAll BACKGROUNDS
            context.controllerTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `jobs-enabled가 켜져 있으면 스케줄링을 켠다`() {
        runCoupon("--spring.profiles.active=worker").use { context ->
            context.containsBeanDefinition(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME) shouldBe
                true
        }
    }

    @Test
    fun `jobs-enabled를 끄면 스케줄러 빈이 있어도 스케줄링을 켜지 않아 돌지 않는다`() {
        runCoupon("--spring.profiles.active=worker", "--coupon.jobs-enabled=false").use { context ->
            context.backgroundTypes() shouldContainAll
                listOf(UsageScheduler::class.java, FirstComeScheduler::class.java)
            context.containsBeanDefinition(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME) shouldBe
                false
        }
    }

    private fun shouldRunEverything(vararg arguments: String) {
        runCoupon(*arguments).use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes() shouldContainAll BACKGROUNDS
        }
    }

    private fun runCoupon(vararg arguments: String): ConfigurableApplicationContext {
        return runDefinitionsOnly(
            application = CouponApplication::class.java,
            arguments = arguments,
        )
    }

    companion object {
        private val CONTROLLERS = listOf(UsageController::class.java, FirstComeController::class.java)
        private val BACKGROUNDS = listOf(
            UsageScheduler::class.java,
            FirstComeScheduler::class.java,
            FirstComeIssueListener::class.java,
            UsageCommandListener::class.java,
        )
    }
}
