package com.commerce.order.common.presentation

import com.commerce.order.OrderApplication
import com.commerce.order.config.SchedulingConfig
import com.commerce.order.ordering.presentation.api.OrderController
import com.commerce.order.ordering.presentation.scheduler.ExpireUnpaidOrdersScheduler
import com.commerce.order.outbox.presentation.scheduler.RelayOrderEventsScheduler
import com.commerce.order.payment.presentation.api.DevController
import com.commerce.order.payment.presentation.api.PaymentController
import com.commerce.order.payment.presentation.consumer.CouponReplyListener
import com.commerce.order.payment.presentation.scheduler.RelayCouponCommandsScheduler
import com.commerce.order.product.presentation.api.InternalProductController
import com.commerce.order.product.presentation.api.ProductAdminController
import com.commerce.order.product.presentation.api.ProductController
import com.commerce.order.product.presentation.scheduler.RelayProductEventsScheduler
import com.commerce.support.backgroundTypes
import com.commerce.support.controllerTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext

class OrderRoleTest {
    @Test
    fun `한 실행 모듈에서 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        shouldRunEverything()
    }

    @Test
    fun `jobs-enabled가 false이면 스케줄링 설정과 아웃박스 릴레이 활성화가 꺼진다`() {
        runOrder("--commerce.jobs-enabled=false").use { context ->
            context.backgroundTypes() shouldNotContain SchedulingConfig::class.java
            context.backgroundTypes() shouldNotContain RelayOrderEventsScheduler::class.java
            context.backgroundTypes() shouldNotContain RelayProductEventsScheduler::class.java
            context.backgroundTypes() shouldNotContain RelayCouponCommandsScheduler::class.java
        }
    }

    private fun shouldRunEverything() {
        runOrder().use { context ->
            context.controllerTypes() shouldContainAll listOf(
                OrderController::class.java,
                PaymentController::class.java,
                DevController::class.java,
                ProductController::class.java,
                ProductAdminController::class.java,
                InternalProductController::class.java,
            )
            context.backgroundTypes() shouldContainAll BACKGROUNDS
        }
    }

    private fun runOrder(vararg arguments: String): ConfigurableApplicationContext {
        return runDefinitionsOnly(
            application = OrderApplication::class.java,
            arguments = arguments,
        )
    }

    companion object {
        private val BACKGROUNDS = listOf(
            ExpireUnpaidOrdersScheduler::class.java,
            RelayOrderEventsScheduler::class.java,
            RelayProductEventsScheduler::class.java,
            RelayCouponCommandsScheduler::class.java,
            SchedulingConfig::class.java,
            CouponReplyListener::class.java,
        )
    }
}
