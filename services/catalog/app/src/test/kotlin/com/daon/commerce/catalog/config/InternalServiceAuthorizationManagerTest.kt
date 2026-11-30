package com.daon.commerce.catalog.config

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import jakarta.servlet.http.HttpServletRequest
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import java.util.function.Supplier

class InternalServiceAuthorizationManagerTest :
    DescribeSpec({
        val authorizationManager = InternalServiceAuthorizationManager("expected-token")

        fun isGranted(presentedToken: String?): Boolean {
            val request = mockk<HttpServletRequest>()
            every { request.getHeader("X-Internal-Service-Token") } returns presentedToken
            return authorizationManager.authorize(Supplier { null }, RequestAuthorizationContext(request))!!.isGranted
        }

        describe("내부 서비스 토큰 검사") {
            it("토큰이 없거나 틀리면 거절한다") {
                isGranted(null) shouldBe false
                isGranted("") shouldBe false
                isGranted("expected-token-extra") shouldBe false
                isGranted("other-token") shouldBe false
            }

            it("토큰이 같으면 허용한다") {
                isGranted("expected-token") shouldBe true
            }
        }
    })
