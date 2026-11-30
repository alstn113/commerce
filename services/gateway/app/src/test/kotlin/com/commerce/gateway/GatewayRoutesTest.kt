package com.commerce.gateway

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.cloud.gateway.config.GatewayProperties
import org.springframework.core.io.ClassPathResource

class GatewayRoutesTest :
    DescribeSpec({
        val propertySource = YamlPropertySourceLoader()
            .load("gateway", ClassPathResource("application.yml"))
            .single()
        val routes = Binder(ConfigurationPropertySources.from(propertySource).filterNotNull())
            .bind("spring.cloud.gateway.server.webflux", GatewayProperties::class.java)
            .get()
            .routes
        val paths = routes
            .flatMap { route -> route.predicates }
            .filter { predicate -> predicate.name == "Path" }
            .flatMap { predicate -> predicate.args.values }

        describe("라우트 표") {
            it("바깥 API 라우트만 있다") {
                routes.map { route -> route.id } shouldContainExactlyInAnyOrder listOf(
                    "user-account",
                    "user",
                    "order",
                    "order-product-webhook",
                    "product-read",
                    "order-product-admin",
                    "coupon-first-come",
                    "coupon",
                    "coupon-mine",
                    "notification",
                    "catalog",
                    "display-exhibition",
                    "display-admin",
                )
            }

            it("내부·개발·운영 경로와 전체를 받는 경로는 라우팅하지 않는다") {
                paths shouldContain "/api/v1/orders/**"
                paths.none { path ->
                    path == "/**" || listOf("/internal", "/dev", "/actuator").any { prefix -> path.startsWith(prefix) }
                } shouldBe true
            }

            it("catalog 라우트는 공개 검색·인기 읽기 요청만 catalog 서비스로 보낸다") {
                val catalogRoute = routes.single { route -> route.id == "catalog" }

                catalogRoute.uri.toString() shouldBe "lb://catalog"
                catalogRoute.predicates.map { predicate -> predicate.name to predicate.args.values.toList() } shouldBe
                    listOf(
                        "Method" to listOf("GET"),
                        "Path" to listOf("/api/v1/catalog/search", "/api/v1/catalog/popular"),
                    )
            }

            it("상품 조회 라우트는 읽기만, 변경 라우트는 POST·PATCH·DELETE만 상품과 SKU 경로로 order에 보낸다") {
                val readRoute = routes.single { route -> route.id == "product-read" }
                val createRoute = routes.single { route -> route.id == "order-product-webhook" }
                val adminRoute = routes.single { route -> route.id == "order-product-admin" }

                readRoute.uri.toString() shouldBe "lb://order"
                readRoute.predicates.map { predicate -> predicate.name to predicate.args.values.toList() } shouldBe
                    listOf("Method" to listOf("GET"), "Path" to listOf("/api/v1/products", "/api/v1/products/*"))
                createRoute.predicates.map { predicate -> predicate.name to predicate.args.values.toList() } shouldBe
                    listOf(
                        "Method" to listOf("POST"),
                        "Path" to listOf("/api/v1/products", "/api/v1/products/*/skus", "/api/v1/webhooks/toss"),
                    )
                adminRoute.uri.toString() shouldBe "lb://order"
                adminRoute.predicates.map { predicate -> predicate.name to predicate.args.values.toList() } shouldBe
                    listOf(
                        "Method" to listOf("PATCH", "DELETE"),
                        "Path" to listOf("/api/v1/products/*", "/api/v1/products/*/skus/*"),
                    )
            }

            it("전시 라우트는 공개 읽기 한 경로와 관리 경로만 display 서비스로 보낸다") {
                val readRoute = routes.single { route -> route.id == "display-exhibition" }
                val adminRoute = routes.single { route -> route.id == "display-admin" }

                readRoute.uri.toString() shouldBe "lb://display"
                readRoute.predicates.map { predicate -> predicate.name to predicate.args.values.toList() } shouldBe
                    listOf("Method" to listOf("GET"), "Path" to listOf("/api/v1/display/exhibitions/*"))
                readRoute.filters.map { filter -> filter.name } shouldBe listOf("RequestRateLimiter")
                adminRoute.uri.toString() shouldBe "lb://display"
                adminRoute.predicates.map { predicate -> predicate.name to predicate.args.values.toList() } shouldBe
                    listOf("Path" to listOf("/api/v1/display/admin/**"))
            }

            it("선착순 입장이 쿠폰 전체 라우트보다 앞에 있다") {
                val ids = routes.map { route -> route.id }
                (ids.indexOf("coupon-first-come") < ids.indexOf("coupon")) shouldBe true
            }
        }
    })
