package com.commerce.gateway

import com.commerce.support.Http
import com.commerce.support.TextHttp
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class GatewayDemoTest {
    private val gateway = Http { GatewayEnv.gatewayUrl }
    private val localGateway = Http { GatewayEnv.localGatewayUrl }
    private val demoAssets = listOf(
        "/demo/index.html",
        "/demo/demo.js",
        "/demo/demo.css",
        "/demo/tour.js",
        "/demo/checkout-payment-view.js",
        "/demo/demo-requests.js",
        "/demo/developer-panel.js",
    )

    @BeforeEach
    fun clean() {
        GatewayEnv.upstream.reset()
    }

    @Test
    fun `local 프로필이 아니면 데모 화면과 가짜 PG 승인 키·승인 결과 경로는 404이고 업스트림에 닿지 않는다`() {
        (demoAssets + listOf("/demo/", "/demo", "/demo/setup.json")).forEach { path ->
            TextHttp.get(GatewayEnv.gatewayUrl + path).status shouldBe 404
        }
        gateway.post("/dev/toss/authenticate", mapOf("orderId" to "a_1", "amount" to 1_000)).status shouldBe 404
        gateway.post("/dev/toss/faults", mapOf("fault" to "DECLINE")).status shouldBe 404
        gateway.get("/dev/toss/faults").status shouldBe 404

        GatewayEnv.upstream.requests.shouldBeEmpty()
    }

    @Test
    fun `local 프로필이면 데모 화면을 내주고 dev 경로는 승인 키 발급과 승인 결과 지정만 order로 보낸다`() {
        val index = TextHttp.get(GatewayEnv.localGatewayUrl + "/demo/")

        index.status shouldBe 200
        (index.body as String) shouldContain "<title>"
        demoAssets.forEach { path ->
            TextHttp.get(GatewayEnv.localGatewayUrl + path).status shouldBe 200
        }
        val setup = TextHttp.get(GatewayEnv.localGatewayUrl + "/demo/setup.json")
        setup.status shouldBe 200
        setup.body shouldBe """{"first":41,"normal":72,"exhibition":9}"""
        TextHttp.get(GatewayEnv.localGatewayUrl + "/demo").status shouldBe 307
        TextHttp.get(GatewayEnv.localGatewayUrl + "/demo/missing.js").status shouldBe 404
        GatewayEnv.upstream.requests.shouldBeEmpty()

        localGateway.post("/dev/toss/authenticate", mapOf("orderId" to "a_1", "amount" to 1_000)).status shouldBe 401
        localGateway.post("/dev/toss/faults", mapOf("fault" to "DECLINE")).status shouldBe 401
        localGateway.get("/dev/toss/faults").status shouldBe 401
        GatewayEnv.upstream.requests.map { request -> request.method to request.path } shouldBe
            listOf("POST" to "/dev/toss/authenticate", "POST" to "/dev/toss/faults", "GET" to "/dev/toss/faults")
        GatewayEnv.upstream.reset()
        listOf(
            localGateway.get("/dev/toss/authenticate"),
            localGateway.get("/dev/toss/payments/a_1"),
            localGateway.get("/dev/consistency"),
        ).forEach { response -> response.status shouldBe 404 }
        GatewayEnv.upstream.requests.shouldBeEmpty()
    }
}
