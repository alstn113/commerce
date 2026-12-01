package com.commerce.order.cancel.domain.service

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch

class CancelRequestFingerprinterTest :
    DescribeSpec({
        describe("취소 요청 지문") {
            it("품목 순서가 달라도 같은 수량이면 같은 지문이다") {
                CancelRequestFingerprinter.fingerprint(linkedMapOf(20L to 1, 10L to 2)) shouldBe
                    CancelRequestFingerprinter.fingerprint(linkedMapOf(10L to 2, 20L to 1))
            }
            it("품목이나 수량이 하나라도 다르면 다른 지문이다") {
                val base = CancelRequestFingerprinter.fingerprint(mapOf(10L to 2))
                CancelRequestFingerprinter.fingerprint(mapOf(10L to 1)) shouldNotBe base
                CancelRequestFingerprinter.fingerprint(mapOf(11L to 2)) shouldNotBe base
                CancelRequestFingerprinter.fingerprint(mapOf(10L to 2, 20L to 1)) shouldNotBe base
            }
            it("수량을 정하지 않은 전체 취소는 빈 수량과 다른 지문이다") {
                CancelRequestFingerprinter.fingerprint(null) shouldNotBe
                    CancelRequestFingerprinter.fingerprint(emptyMap())
            }
            it("지문은 소문자 16진수 64자라 열 길이에 맞는다") {
                CancelRequestFingerprinter.fingerprint(mapOf(10L to 2)) shouldMatch Regex("[0-9a-f]{64}")
            }
        }
    })
