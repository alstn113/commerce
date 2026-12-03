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
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.scheduling.config.TaskManagementConfigUtils

class CouponRoleTest {
    @Test
    fun `한 실행 모듈에서 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        runCoupon().use { context ->
            context.controllerTypes() shouldContainAll CONTROLLERS
            context.backgroundTypes() shouldContainAll BACKGROUNDS
        }
    }

    @Test
    fun `jobs-enabled가 켜져 있으면 스케줄링을 켠다`() {
        runCoupon().use { context ->
            context.containsBeanDefinition(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME) shouldBe
                true
        }
    }

    @Test
    fun `jobs-enabled를 끄면 스케줄러 빈이 있어도 스케줄링을 켜지 않아 돌지 않는다`() {
        runCoupon("--coupon.jobs-enabled=false").use { context ->
            context.backgroundTypes() shouldContainAll
                listOf(UsageScheduler::class.java, FirstComeScheduler::class.java)
            context.containsBeanDefinition(TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME) shouldBe
                false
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
