package com.commerce.coupon.firstcome.infra.kafka.dto

import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File
import java.time.Instant

class IssueRequestMessageTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val objectMapper = jacksonObjectMapper()

        describe("선착순 발급 접수 메시지") {
            it("발행하는 JSON은 v1 fixture와 같다") {
                val command = IssueFirstComeCommand(
                    templateId = 7,
                    userId = 1001,
                    requestedAt = Instant.parse("2026-11-27T01:02:03.456Z"),
                )
                val fixture = File(
                    rootDirectory,
                    "tests/support/src/main/resources/contracts/coupon-issue-requests/v1/ISSUE_REQUEST.json",
                ).readText()

                val written = objectMapper.writeValueAsString(IssueRequestMessage.from(command))

                objectMapper.readTree(written) shouldBe objectMapper.readTree(fixture)
            }
        }
    })
