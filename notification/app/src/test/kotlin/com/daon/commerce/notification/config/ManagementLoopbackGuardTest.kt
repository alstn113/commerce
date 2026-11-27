package com.daon.commerce.notification.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import org.springframework.core.env.AbstractEnvironment
import org.springframework.core.env.MapPropertySource

class ManagementLoopbackGuardTest :
    DescribeSpec({
        fun environmentOf(vararg properties: Pair<String, String>): AbstractEnvironment {
            return object : AbstractEnvironment() {}.also { environment ->
                environment.propertySources.addFirst(MapPropertySource("test", mapOf(*properties)))
            }
        }

        describe("관리 포트 검사") {
            it("관리 포트가 닫혀 있으면 주소를 보지 않고 통과한다") {
                ManagementLoopbackGuard(
                    environmentOf(
                        "server.port" to "8080",
                        "management.server.port" to "-1",
                        "management.server.address" to "0.0.0.0",
                    ),
                )
            }

            it("서비스와 다른 포트가 루프백 주소에만 열리면 통과한다") {
                ManagementLoopbackGuard(
                    environmentOf(
                        "server.port" to "8080",
                        "management.server.port" to "9080",
                        "management.server.address" to "127.0.0.1",
                    ),
                )
            }

            it("주소가 와일드카드로 풀리면 기동을 거절한다") {
                shouldThrow<IllegalStateException> {
                    ManagementLoopbackGuard(
                        environmentOf(
                            "server.port" to "8080",
                            "management.server.port" to "9080",
                            "management.server.address" to "0.0.0.0",
                        ),
                    )
                }
            }

            it("주소가 비어 있으면 기동을 거절한다") {
                shouldThrow<IllegalStateException> {
                    ManagementLoopbackGuard(
                        environmentOf(
                            "server.port" to "8080",
                            "management.server.port" to "9080",
                            "management.server.address" to " ",
                        ),
                    )
                }
            }

            it("관리 포트가 서비스 포트와 같으면 기동을 거절한다") {
                shouldThrow<IllegalStateException> {
                    ManagementLoopbackGuard(
                        environmentOf(
                            "server.port" to "8080",
                            "management.server.port" to "8080",
                        ),
                    )
                }
            }

            it("관리 포트가 정해지지 않으면 서비스 포트와 같다고 보고 기동을 거절한다") {
                shouldThrow<IllegalStateException> {
                    ManagementLoopbackGuard(environmentOf("server.port" to "8080"))
                }
            }
        }
    })
