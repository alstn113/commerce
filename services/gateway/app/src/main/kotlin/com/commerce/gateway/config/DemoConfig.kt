package com.commerce.gateway.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.gateway.route.RouteLocator
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile
import org.springframework.core.io.ClassPathResource
import org.springframework.core.io.FileSystemResource
import org.springframework.http.CacheControl
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.server.RouterFunction
import org.springframework.web.reactive.function.server.ServerResponse
import org.springframework.web.reactive.function.server.router
import reactor.core.publisher.Mono
import reactor.core.scheduler.Schedulers
import java.net.URI

@Configuration
@Profile("local")
class DemoConfig {
    @Bean
    fun demoPages(@Value("\${commerce.demo.seed-config}") seedConfigPath: String): RouterFunction<ServerResponse> {
        val index = ClassPathResource("demo/index.html")
        val seedConfig = FileSystemResource(seedConfigPath)
        return router {
            GET("/demo/") {
                ServerResponse.ok().contentType(MediaType.TEXT_HTML).bodyValue(index)
            }
            GET("/demo") {
                ServerResponse.temporaryRedirect(URI.create("/demo/")).build()
            }
            GET("/demo/setup.json") {
                Mono
                    .fromCallable { seedConfig.isReadable }
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap { readable ->
                        if (readable) {
                            ServerResponse
                                .ok()
                                .contentType(MediaType.APPLICATION_JSON)
                                .cacheControl(CacheControl.noStore())
                                .bodyValue(seedConfig)
                        } else {
                            ServerResponse.notFound().cacheControl(CacheControl.noStore()).build()
                        }
                    }
            }
            resources("/demo/**", ClassPathResource("demo/"))
        }
    }

    // 왜: 가짜 PG의 승인 키와 다음 승인 결과(거절·응답 유실)는 order의 /dev가 다루는데 앞문은 /dev를 막아서, 데모 화면이 부를 이 경로들만 local에서 연다
    @Bean
    fun demoFakePaymentRoutes(
        builder: RouteLocatorBuilder,
        gatewayUpstreamProperties: GatewayUpstreamProperties,
    ): RouteLocator {
        val orderUpstream = gatewayUpstreamProperties.order
        return builder
            .routes()
            .route("demo-fake-payment-key") { predicates ->
                predicates
                    .method(HttpMethod.POST)
                    .and()
                    .path("/dev/toss/authenticate")
                    .uri(orderUpstream)
            }.route("demo-fake-payment-faults") { predicates ->
                predicates
                    .method(HttpMethod.POST, HttpMethod.GET)
                    .and()
                    .path("/dev/toss/faults")
                    .uri(orderUpstream)
            }.build()
    }
}
