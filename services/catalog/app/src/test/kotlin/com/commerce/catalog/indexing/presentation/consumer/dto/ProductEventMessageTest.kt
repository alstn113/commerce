package com.commerce.catalog.indexing.presentation.consumer.dto

import com.commerce.catalog.indexing.application.exception.InvalidProductEventException
import com.commerce.catalog.indexing.domain.ProductEventOrigin
import com.commerce.catalog.indexing.domain.ProductEventRecord
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.io.File
import java.time.Instant

class ProductEventMessageTest :
    DescribeSpec({
        val rootDirectory = generateSequence(File("").absoluteFile) { directory -> directory.parentFile }
            .first { directory -> File(directory, "settings.gradle.kts").exists() }
        val objectMapper = jacksonObjectMapper()

        fun fixture(type: String, legacy: Boolean = false): String {
            val directory = if (legacy) "legacy/" else ""
            return File(
                rootDirectory,
                "tests/support/src/main/resources/contracts/product-events/v1/$directory$type.json",
            ).readText()
        }

        fun originOf(key: String?, value: String): ProductEventOrigin {
            return ProductEventOrigin(
                topic = "product-events",
                partition = 0,
                offset = 1,
                key = key,
                value = value,
                signature = null,
            )
        }

        fun edited(edit: (ObjectNode) -> Unit): String {
            val node = objectMapper.readTree(fixture("PRODUCT_UPDATED")) as ObjectNode
            edit(node)
            return node.toString()
        }

        fun recordOf(json: String, key: String? = "42"): ProductEventRecord {
            return objectMapper.readValue(json, ProductEventMessage::class.java).toRecord(originOf(key, json))
        }

        describe("상품 사건 v1 fixture") {
            it("생성·수정·삭제 사건은 같은 모양으로 읽고 삭제는 DELETED 상태 문서가 된다") {
                val created = recordOf(fixture("PRODUCT_CREATED")).document
                val updated = recordOf(fixture("PRODUCT_UPDATED")).document
                val deleted = recordOf(fixture("PRODUCT_DELETED")).document

                created.version shouldBe 1
                updated.version shouldBe 7
                updated.name shouldBe "애플워치 SE 44mm"
                updated.category shouldBe "cat-017"
                updated.price shouldBe 299_000
                updated.status shouldBe "ON_SALE"
                updated.occurredAt shouldBe Instant.parse("2026-11-27T01:02:03.456Z")
                deleted.version shouldBe 8
                deleted.status shouldBe "DELETED"
            }

            it("옵션 축 이름과 SKU 목록이 실린 새 모양도 색인 문서는 같은 필드만 쓴다") {
                val updated = recordOf(fixture("PRODUCT_UPDATED")).document

                updated.version shouldBe 7
                updated.price shouldBe 299_000
                updated.status shouldBe "ON_SALE"
            }

            it("옵션 축 이름과 SKU 목록이 없는 구 생산자 사건도 읽는다") {
                val created = recordOf(fixture("PRODUCT_CREATED", legacy = true)).document
                val updated = recordOf(fixture("PRODUCT_UPDATED", legacy = true)).document
                val deleted = recordOf(fixture("PRODUCT_DELETED", legacy = true)).document

                created.version shouldBe 1
                updated.price shouldBe 299_000
                updated.name shouldBe "애플워치 SE 44mm"
                deleted.status shouldBe "DELETED"
            }

            it("모르는 필드가 있어도 읽고 모르는 status 값도 그대로 가져온다") {
                val json = edited { node ->
                    node.put("extra", "ignored")
                    (node.get("data") as ObjectNode).put("stock", 9).put("status", "ALIEN")
                }

                recordOf(json).document.status shouldBe "ALIEN"
            }
        }

        describe("거절하는 사건") {
            it("지원하지 않는 schemaVersion이면 거절한다") {
                shouldThrow<InvalidProductEventException> {
                    recordOf(edited { node -> node.put("schemaVersion", 2) })
                }
            }

            it("version이 1 미만이거나 2의 53제곱을 넘으면 독 메시지다") {
                listOf(0L, -1L, 9_007_199_254_740_992L).forEach { version ->
                    shouldThrow<InvalidProductEventException> {
                        recordOf(edited { node -> node.put("version", version) })
                    }
                }
                recordOf(edited { node -> node.put("version", 9_007_199_254_740_991L) }).document.version shouldBe
                    9_007_199_254_740_991L
            }

            it("order가 받는 양수 Long 가격은 값이 아무리 커도 받는다") {
                listOf(1_000_000_000_001L, Long.MAX_VALUE).forEach { price ->
                    recordOf(edited { node -> (node.get("data") as ObjectNode).put("price", price) })
                        .document
                        .price shouldBe price
                }
            }

            it("키가 상품 ID와 다르거나 없으면 거절한다") {
                shouldThrow<InvalidProductEventException> { recordOf(fixture("PRODUCT_UPDATED"), key = "43") }
                shouldThrow<InvalidProductEventException> { recordOf(fixture("PRODUCT_UPDATED"), key = null) }
            }

            it("이름·카테고리·상태·가격·이벤트 ID가 범위를 벗어나면 거절한다") {
                listOf<(ObjectNode) -> Unit>(
                    { node -> (node.get("data") as ObjectNode).put("name", "가".repeat(101)) },
                    { node -> (node.get("data") as ObjectNode).put("name", " ") },
                    { node -> (node.get("data") as ObjectNode).put("category", "c".repeat(41)) },
                    { node -> (node.get("data") as ObjectNode).put("status", "") },
                    { node -> (node.get("data") as ObjectNode).put("price", -1) },
                    { node -> node.put("eventId", "x".repeat(37)) },
                    { node -> node.put("productId", 0) },
                ).forEach { edit ->
                    shouldThrow<InvalidProductEventException> { recordOf(edited(edit), key = "42") }
                }
            }
        }
    })
