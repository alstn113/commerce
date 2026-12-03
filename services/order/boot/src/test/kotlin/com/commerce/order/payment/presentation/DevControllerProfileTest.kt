package com.commerce.order.payment.presentation

import com.commerce.order.payment.presentation.api.DevController
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext

class DevControllerProfileTest {
    @Test
    fun `개발용 컨트롤러는 local이나 test 프로필일 때만 빈으로 등록된다`() {
        val registered = mapOf(
            listOf("local") to true,
            listOf("test") to true,
            listOf("prod") to false,
            emptyList<String>() to false,
        )

        registered.forEach { (profiles, expected) ->
            isRegistered(profiles) shouldBe expected
        }
    }

    private fun isRegistered(profiles: List<String>): Boolean {
        return AnnotationConfigApplicationContext().use { context ->
            context.environment.setActiveProfiles(*profiles.toTypedArray())
            context.register(DevController::class.java)
            context.containsBeanDefinition("devController")
        }
    }
}
