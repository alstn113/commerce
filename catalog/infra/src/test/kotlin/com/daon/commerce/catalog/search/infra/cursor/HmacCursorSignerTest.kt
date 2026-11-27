package com.daon.commerce.catalog.search.infra.cursor

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch

class HmacCursorSignerTest :
    DescribeSpec({
        describe("검색 커서 서명") {
            it("같은 키와 내용이면 같은 서명이고 URL에 그대로 쓸 수 있는 문자만 쓴다") {
                val signer = HmacCursorSigner("service-token")

                signer.sign("SEARCH|1a2b||5") shouldBe HmacCursorSigner("service-token").sign("SEARCH|1a2b||5")
                signer.sign("SEARCH|1a2b||5") shouldMatch Regex("[A-Za-z0-9_-]{43}")
            }

            it("내용이나 키가 하나라도 다르면 서명이 다르다") {
                val signer = HmacCursorSigner("service-token")

                signer.sign("SEARCH|1a2b||5") shouldNotBe signer.sign("DATABASE|1a2b||5")
                signer.sign("SEARCH|1a2b||5") shouldNotBe HmacCursorSigner("other-token").sign("SEARCH|1a2b||5")
            }
        }
    })
