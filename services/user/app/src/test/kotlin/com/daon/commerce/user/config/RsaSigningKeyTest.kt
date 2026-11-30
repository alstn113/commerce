package com.daon.commerce.user.config

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.security.KeyPairGenerator
import java.util.Base64

class RsaSigningKeyTest :
    DescribeSpec({
        describe("서명 키") {
            it("설정한 PKCS#8 PEM 개인 키에서 같은 공개 키와 고정된 키 ID를 만든다") {
                val generator = KeyPairGenerator.getInstance("RSA")
                generator.initialize(2048)
                val keyPair = generator.generateKeyPair()
                val body = Base64.getMimeEncoder().encodeToString(keyPair.private.encoded)
                val pem = "-----BEGIN PRIVATE KEY-----\n$body\n-----END PRIVATE KEY-----\n"

                val signingKey = rsaSigningKey(pem)

                signingKey.toRSAPublicKey() shouldBe keyPair.public
                signingKey.keyID shouldBe rsaSigningKey(pem).keyID
            }

            it("설정이 비어 있으면 기동할 때마다 새 키를 만든다") {
                rsaSigningKey("").keyID shouldNotBe rsaSigningKey(null).keyID
            }
        }
    })
