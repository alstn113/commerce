package com.daon.commerce.catalog.indexing.infra.kafka

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File

class HmacMessageSignerTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val vector = jacksonObjectMapper().readTree(
            File(rootDirectory, "tests/system/src/test/resources/contracts/product-events/v1/signature-vector.json"),
        )

        describe("상품 사건 서명") {
            it("order가 쓰는 서명 벡터와 같은 서명을 만든다") {
                HmacMessageSigner(vector["secret"].asString()).sign(
                    topic = vector["topic"].asString(),
                    key = vector["key"].asString(),
                    value = vector["value"].asString(),
                ) shouldBe vector["signature"].asString()
            }

            it("토픽이나 키나 본문이 다르거나 다른 비밀로 만들면 서명이 달라진다") {
                val signer = HmacMessageSigner(vector["secret"].asString())
                val signature = vector["signature"].asString()
                val topic = vector["topic"].asString()
                val key = vector["key"].asString()
                val value = vector["value"].asString()

                signer.sign(topic = "$topic.DLT", key = key, value = value) shouldNotBe signature
                signer.sign(topic = topic, key = "43", value = value) shouldNotBe signature
                signer.sign(topic = topic, key = key, value = "$value ") shouldNotBe signature
                HmacMessageSigner("other-secret").sign(topic = topic, key = key, value = value) shouldNotBe signature
            }
        }
    })
