package com.daon.commerce.order.common.presentation

import com.daon.commerce.order.OrderApplication
import com.daon.commerce.order.config.SchedulingConfig
import com.daon.commerce.order.ordering.presentation.api.OrderController
import com.daon.commerce.order.ordering.presentation.scheduler.ExpireUnpaidOrdersScheduler
import com.daon.commerce.order.payment.presentation.api.DevController
import com.daon.commerce.order.payment.presentation.api.PaymentController
import com.daon.commerce.order.payment.presentation.consumer.CouponReplyListener
import com.daon.commerce.order.product.presentation.api.InternalProductController
import com.daon.commerce.order.product.presentation.api.ProductController
import com.daon.commerce.order.product.presentation.scheduler.RelayProductEventsScheduler
import com.daon.commerce.system.support.backgroundTypes
import com.daon.commerce.system.support.causes
import com.daon.commerce.system.support.controllerTypes
import com.daon.commerce.system.support.runDefinitionsOnly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.context.ConfigurableApplicationContext

class OrderRoleTest {
    @Test
    fun `role을 주지 않으면 컨트롤러와 스케줄러와 Kafka 소비자가 모두 뜬다`() {
        runOrder().use { context ->
            context.controllerTypes() shouldContainAll listOf(
                OrderController::class.java,
                PaymentController::class.java,
                DevController::class.java,
                ProductController::class.java,
                InternalProductController::class.java,
            )
            context.backgroundTypes() shouldContainAll listOf(
                ExpireUnpaidOrdersScheduler::class.java,
                RelayProductEventsScheduler::class.java,
                SchedulingConfig::class.java,
                CouponReplyListener::class.java,
            )
        }
    }

    @Test
    fun `role이 api이면 컨트롤러만 뜨고 스케줄러와 Kafka 소비자는 없다`() {
        runOrder("--commerce.role=api").use { context ->
            context.controllerTypes() shouldContain OrderController::class.java
            context.backgroundTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role이 worker이면 스케줄러와 Kafka 소비자만 뜨고 컨트롤러는 없다`() {
        runOrder("--commerce.role=worker").use { context ->
            context.backgroundTypes() shouldContainAll listOf(
                ExpireUnpaidOrdersScheduler::class.java,
                RelayProductEventsScheduler::class.java,
                SchedulingConfig::class.java,
                CouponReplyListener::class.java,
            )
            context.controllerTypes().shouldBeEmpty()
        }
    }

    @Test
    fun `role 값을 잘못 쓰면 조용히 넘어가지 않고 기동에 실패한다`() {
        val failure = shouldThrow<Exception> { runOrder("--commerce.role=wroker") }
        failure.causes().filterIsInstance<BindException>().first().name.toString() shouldBe "commerce.role"
    }

    private fun runOrder(vararg arguments: String): ConfigurableApplicationContext {
        return runDefinitionsOnly(
            application = OrderApplication::class.java,
            configName = "order",
            arguments = arguments,
        )
    }
}
