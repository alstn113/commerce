package com.daon.commerce.catalog.ranking.domain

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.time.Duration
import java.time.Instant

class RankingWindowTest :
    DescribeSpec({
        val window = RankingWindow(bucketDuration = Duration.ofHours(1), bucketCount = 24)
        val now = Instant.parse("2026-11-26T03:30:00Z")

        describe("랭킹 창") {
            it("버킷 번호는 UTC 정시 기준 1시간 단위로 정한다") {
                val bucket = window.bucketOf(now)

                window.startOf(bucket) shouldBe Instant.parse("2026-11-26T03:00:00Z")
                window.endOf(bucket) shouldBe Instant.parse("2026-11-26T04:00:00Z")
                window.bucketOf(Instant.parse("2026-11-26T03:59:59.999Z")) shouldBe bucket
                window.bucketOf(Instant.parse("2026-11-26T04:00:00Z")) shouldBe bucket + 1
            }

            it("창은 현재 버킷까지 24개를 오래된 것부터 돌려준다") {
                val buckets = window.bucketsAt(now)

                buckets.size shouldBe 24
                buckets.last() shouldBe window.bucketOf(now)
                buckets.first() shouldBe window.bucketOf(now) - 23
                window.startOf(buckets.first()) shouldBe Instant.parse("2026-11-25T04:00:00Z")
            }

            it("버킷은 창을 벗어난 뒤 한 버킷이 더 지난 시각까지 산다") {
                val bucket = window.bucketOf(now)

                window.expiresAt(bucket) shouldBe window.startOf(bucket + 25)
            }

            it("창의 전체 길이는 버킷 길이와 개수의 곱이다") {
                window.totalDuration() shouldBe Duration.ofHours(24)
            }

            it("길이가 0이거나 개수가 1보다 작으면 만들지 못한다") {
                shouldThrow<IllegalArgumentException> { RankingWindow(Duration.ZERO, 24) }
                shouldThrow<IllegalArgumentException> { RankingWindow(Duration.ofHours(1), 0) }
            }
        }
    })
