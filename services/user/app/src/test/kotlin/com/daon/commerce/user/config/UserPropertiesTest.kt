package com.daon.commerce.user.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class UserPropertiesTest :
    DescribeSpec({
        describe("서명 키 설정") {
            it("키가 없고 키 생성도 꺼져 있으면 설정을 만들지 못해 기동이 실패한다") {
                shouldThrow<IllegalArgumentException> {
                    UserProperties(
                        tokenIssuer = "http://user-service",
                        accessTokenTtl = Duration.ofMinutes(15),
                        signingKey = "",
                        generateSigningKey = false,
                    )
                }
            }

            it("키 생성을 켠 테스트·로컬에서는 키 없이 만든다") {
                val userProperties = UserProperties(
                    tokenIssuer = "http://user-service",
                    accessTokenTtl = Duration.ofMinutes(15),
                    signingKey = null,
                    generateSigningKey = true,
                )
                userProperties.generateSigningKey shouldBe true
            }
        }
    })
