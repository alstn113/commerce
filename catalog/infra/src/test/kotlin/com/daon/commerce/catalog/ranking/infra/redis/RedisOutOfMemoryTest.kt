package com.daon.commerce.catalog.ranking.infra.redis

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import org.springframework.dao.InvalidDataAccessApiUsageException
import org.springframework.data.redis.RedisSystemException

class RedisOutOfMemoryTest :
    DescribeSpec({
        describe("Redis 메모리 부족 판별") {
            it("원인 사슬 어딘가에 OOM 응답이 있으면 메모리 부족으로 본다") {
                val exception = RedisSystemException(
                    "Error in execution",
                    IllegalStateException("OOM command not allowed when used memory > 'maxmemory'."),
                )

                exception.isOutOfMemory() shouldBe true
            }

            it("스크립트 오류에 OOM 문구가 섞여 있어도 메모리 부족으로 본다") {
                val exception = InvalidDataAccessApiUsageException(
                    "ERR OOM command not allowed when used memory > 'maxmemory'. script: apply",
                )

                exception.isOutOfMemory() shouldBe true
            }

            it("키 타입 오류나 연결 오류는 메모리 부족이 아니다") {
                RedisSystemException(
                    "x",
                    IllegalStateException("WRONGTYPE Operation against a key"),
                ).isOutOfMemory() shouldBe
                    false
                RedisSystemException("x", IllegalStateException("Connection refused")).isOutOfMemory() shouldBe false
            }
        }
    })
