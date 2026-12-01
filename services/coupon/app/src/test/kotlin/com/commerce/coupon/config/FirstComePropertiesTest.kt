package com.commerce.coupon.config

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource

class FirstComePropertiesTest :
    DescribeSpec({
        fun bound(properties: Map<String, String>): FirstComeProperties {
            return Binder(MapConfigurationPropertySource(properties))
                .bindOrCreate("coupon.first-come", FirstComeProperties::class.java)
        }

        describe("선착순 설정") {
            it("키를 주지 않으면 운영 기본값이다") {
                bound(emptyMap()) shouldBe
                    FirstComeProperties(admitPerSecond = 500, passSeconds = 60, localLimitPerSecond = 2000)
            }
            it("application.yml의 키 이름으로 읽는다") {
                val properties = mapOf(
                    "coupon.first-come.admit-per-second" to "3",
                    "coupon.first-come.pass-seconds" to "5",
                    "coupon.first-come.local-limit-per-second" to "7",
                )

                bound(properties) shouldBe
                    FirstComeProperties(admitPerSecond = 3, passSeconds = 5, localLimitPerSecond = 7)
            }
        }
    })
