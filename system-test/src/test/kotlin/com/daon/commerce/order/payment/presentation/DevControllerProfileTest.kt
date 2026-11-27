package com.daon.commerce.order.payment.presentation

import com.daon.commerce.order.payment.presentation.api.DevController
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.Profile

class DevControllerProfileTest {
    @Test
    fun `개발용 컨트롤러는 local과 test 프로필에서만 빈으로 뜬다`() {
        val profile = DevController::class.java.getAnnotation(Profile::class.java)
        profile.value.toSet() shouldBe setOf("local", "test")
    }
}
