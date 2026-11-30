package com.commerce.order.config

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.context.annotation.AnnotationConfigApplicationContext

class DevSecurityConfigTest :
    DescribeSpec({
        fun registered(vararg profiles: String): Boolean {
            val context = AnnotationConfigApplicationContext()
            context.environment.setActiveProfiles(*profiles)
            context.register(DevSecurityConfig::class.java)
            return context.containsBeanDefinition("devSecurityConfig")
        }

        describe("/dev 보안 설정") {
            it("local과 test 프로필에서만 등록된다") {
                registered("local") shouldBe true
                registered("test") shouldBe true
                registered("prod") shouldBe false
                registered("production", "worker") shouldBe false
                registered() shouldBe false
            }
        }
    })
