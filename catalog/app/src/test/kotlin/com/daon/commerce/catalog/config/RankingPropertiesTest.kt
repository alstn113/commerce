package com.daon.commerce.catalog.config

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class RankingPropertiesTest :
    DescribeSpec({
        describe("랭킹 설정") {
            it("값을 주지 않으면 하루 24버킷과 10초 논리 만료와 60초 서빙 상한으로 만든다") {
                val properties = RankingProperties()

                properties.bucketDuration shouldBe Duration.ofHours(1)
                properties.windowBuckets shouldBe 24
                properties.softTtl shouldBe Duration.ofSeconds(10)
                properties.hardTtl shouldBe Duration.ofSeconds(60)
                properties.candidates shouldBe 200
                properties.snapshotSize shouldBe 100
            }

            it("논리 만료가 서빙 상한보다 길거나 같으면 만들지 못한다") {
                shouldThrow<IllegalArgumentException> {
                    RankingProperties(softTtl = Duration.ofSeconds(60), hardTtl = Duration.ofSeconds(60))
                }
            }

            it("스냅샷이 후보보다 크거나 창이 비면 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { RankingProperties(candidates = 50, snapshotSize = 100) }
                shouldThrow<IllegalArgumentException> { RankingProperties(windowBuckets = 0) }
                shouldThrow<IllegalArgumentException> { RankingProperties(bucketDuration = Duration.ZERO) }
            }

            it("재구축 쪽 크기가 order의 상한을 넘으면 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { RankingProperties(rebuildPageOrders = 5_001) }
                shouldThrow<IllegalArgumentException> { RankingProperties(rebuildAttempts = 0) }
            }
        }
    })
