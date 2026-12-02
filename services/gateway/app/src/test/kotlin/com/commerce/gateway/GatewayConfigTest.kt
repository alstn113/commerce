package com.commerce.gateway

import com.commerce.gateway.config.GatewayConfig
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.core.env.MapPropertySource
import org.springframework.mock.http.server.reactive.MockServerHttpRequest
import org.springframework.mock.web.server.MockServerWebExchange
import java.net.InetSocketAddress

class GatewayConfigTest :
    DescribeSpec({
        fun keyOfResolver(keyResolver: KeyResolver, vararg forwardedFor: String): String? {
            val builder = MockServerHttpRequest
                .get("/api/v1/auth/tokens")
                .remoteAddress(InetSocketAddress("10.0.0.7", 40_000))
            if (forwardedFor.isNotEmpty()) {
                builder.header("X-Forwarded-For", *forwardedFor)
            }
            val request = builder.build()
            return keyResolver.resolve(MockServerWebExchange.from(request)).block()
        }

        fun keyOf(trustedProxyHops: Int, vararg forwardedFor: String): String? {
            return keyOfResolver(GatewayConfig().clientAddressKeyResolver(trustedProxyHops), *forwardedFor)
        }

        describe("요청 제한 키") {
            it("신뢰하는 프록시가 없으면 X-Forwarded-For를 무시하고 접속 주소를 쓴다") {
                keyOf(0) shouldBe "10.0.0.7"
                keyOf(0, "6.6.6.6") shouldBe "10.0.0.7"
            }

            it("ALB 한 대를 믿으면 클라이언트가 보낸 값이 앞에 있어도 ALB가 붙인 마지막 주소를 쓴다") {
                keyOf(1, "9.9.9.9") shouldBe "9.9.9.9"
                keyOf(1, "6.6.6.6, 9.9.9.9") shouldBe "9.9.9.9"
                keyOf(1, "6.6.6.6, 7.7.7.7, 9.9.9.9") shouldBe "9.9.9.9"
            }

            it("프록시가 둘이면 오른쪽에서 두 번째 주소를 쓰고 위조한 앞쪽 값은 읽지 않는다") {
                keyOf(2, "6.6.6.6, 9.9.9.9, 10.1.1.1") shouldBe "9.9.9.9"
                keyOf(2, "9.9.9.9, 10.1.1.1") shouldBe "9.9.9.9"
            }

            it("설정한 신뢰 프록시 홉 수로 요청 제한 키를 결정한다") {
                AnnotationConfigApplicationContext().use { context ->
                    context.environment.propertySources.addFirst(
                        MapPropertySource("test", mapOf("commerce.rate-limit.trusted-proxy-hops" to "1")),
                    )
                    context.register(GatewayConfig::class.java)
                    context.refresh()

                    val keyResolver = context.getBean(KeyResolver::class.java)
                    keyOfResolver(keyResolver, "6.6.6.6, 9.9.9.9") shouldBe "9.9.9.9"
                }
            }

            it("헤더가 없거나 여러 개이거나 비어 있으면 접속 주소를 쓴다") {
                keyOf(1) shouldBe "10.0.0.7"
                keyOf(1, "6.6.6.6", "9.9.9.9") shouldBe "10.0.0.7"
                keyOf(1, " ") shouldBe "10.0.0.7"
            }

            it("홉 수가 음수이면 기동에 실패한다") {
                shouldThrow<IllegalArgumentException> {
                    GatewayConfig().clientAddressKeyResolver(trustedProxyHops = -1)
                }
            }
        }
    })
