package com.commerce.coupon.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import java.time.Duration

class ConsumerBackoffPropertiesTest :
    DescribeSpec({
        fun bound(properties: Map<String, String>): ConsumerBackoffProperties {
            return Binder(MapConfigurationPropertySource(properties))
                .bindOrCreate("coupon.kafka.consumer-backoff", ConsumerBackoffProperties::class.java)
        }

        describe("소비자 재시도 대기 설정") {
            it("키를 주지 않으면 운영 기본값인 0.5초에서 두 배씩 늘어 30초까지다") {
                bound(emptyMap()) shouldBe
                    ConsumerBackoffProperties(
                        initial = Duration.ofMillis(500),
                        multiplier = 2.0,
                        max = Duration.ofSeconds(30),
                    )
            }
            it("시험이 줄여 쓰는 키 이름으로 읽는다") {
                val properties = mapOf(
                    "coupon.kafka.consumer-backoff.initial" to "20ms",
                    "coupon.kafka.consumer-backoff.max" to "200ms",
                )

                bound(properties) shouldBe
                    ConsumerBackoffProperties(
                        initial = Duration.ofMillis(20),
                        multiplier = 2.0,
                        max = Duration.ofMillis(200),
                    )
            }
            it("최대 대기가 처음 대기보다 짧으면 설정을 만들지 못한다") {
                shouldThrow<IllegalArgumentException> {
                    ConsumerBackoffProperties(
                        initial = Duration.ofSeconds(1),
                        multiplier = 2.0,
                        max = Duration.ofMillis(1),
                    )
                }
            }
        }
    })
