package com.daon.commerce.coupon.usage.infra.kafka

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File

class HmacMessageSignerTest :
    DescribeSpec({
        val rootDirectory =
            generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
                .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val vector =
            jacksonObjectMapper().readTree(
                File(rootDirectory, "tests/system/src/test/resources/contracts/usage-signature/v1/vector.json"),
            )
        val signer = HmacMessageSigner(vector["secret"].asString())

        describe("메시지 서명") {
            it("공용 테스트 벡터와 같은 서명을 만든다") {
                val signature =
                    signer.sign(
                        topic = vector["topic"].asString(),
                        key = vector["key"].asString(),
                        value = vector["value"].asString(),
                    )

                signature shouldBe vector["signature"].asString()
            }

            it("토픽이나 키나 본문이 하나라도 다르면 서명이 달라진다") {
                val topic = vector["topic"].asString()
                val key = vector["key"].asString()
                val value = vector["value"].asString()
                val signature = signer.sign(topic = topic, key = key, value = value)

                signer.sign(topic = "$topic.DLT", key = key, value = value) shouldNotBe signature
                signer.sign(topic = topic, key = "56", value = value) shouldNotBe signature
                signer.sign(topic = topic, key = key, value = "$value ") shouldNotBe signature
            }

            it("다른 키로는 같은 서명을 만들 수 없다") {
                val other = HmacMessageSigner("other-secret")

                other.sign(
                    topic = vector["topic"].asString(),
                    key = vector["key"].asString(),
                    value = vector["value"].asString(),
                ) shouldNotBe vector["signature"].asString()
            }
        }
    })
