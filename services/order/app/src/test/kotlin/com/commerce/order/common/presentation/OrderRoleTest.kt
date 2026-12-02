package com.commerce.order.common.presentation

import com.commerce.order.OrderApplication
import com.commerce.order.config.SchedulingConfig
import com.commerce.order.ordering.presentation.api.OrderController
import com.commerce.order.ordering.presentation.scheduler.ExpireUnpaidOrdersScheduler
import com.commerce.order.payment.presentation.api.DevController
import com.commerce.order.payment.presentation.api.PaymentController
import com.commerce.order.payment.presentation.consumer.CouponReplyListener
import com.commerce.order.product.presentation.api.InternalProductController
import com.commerce.order.product.presentation.api.ProductAdminController
import com.commerce.order.product.presentation.api.ProductController
import com.commerce.order.product.presentation.scheduler.RelayProductEventsScheduler
import com.commerce.support.backgroundTypes
import com.commerce.support.controllerTypes
import com.commerce.support.runDefinitionsOnly
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import org.junit.jupiter.api.Test
import org.springframework.context.ConfigurableApplicationContext

class OrderRoleTest {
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
        runOrder("--spring.profiles.active=api").use { context ->
            context.controllerTypes() shouldContainAll listOf(
                OrderController::class.java,
                ProductAdminController::class.java,
            )
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `worker 프로필이면 스케줄러와 Kafka 소비자만 뜨고 컨트롤러는 없다`() {
        runOrder("--spring.profiles.active=worker").use { context ->
            context.backgroundTypes() shouldContainAll BACKGROUNDS
            context.controllerTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `jobs-enabled가 false이면 스케줄링 설정이 뜨지 않아 스케줄러가 있어도 돌지 않는다`() {
        runOrder("--commerce.jobs-enabled=false").use { context ->
            context.backgroundTypes() shouldNotContain SchedulingConfig::class.java
        }
    }

    private fun shouldRunEverything(vararg arguments: String) {
        runOrder(*arguments).use { context ->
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
            RelayProductEventsScheduler::class.java,
            SchedulingConfig::class.java,
            CouponReplyListener::class.java,
        )
    }
}
