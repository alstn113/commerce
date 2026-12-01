package com.commerce.gateway.config

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver
import org.springframework.cloud.gateway.support.ipresolver.RemoteAddressResolver
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import reactor.core.publisher.Mono

@Configuration
@EnableConfigurationProperties(RateLimitProperties::class)
class GatewayConfig {
    // 왜: ALB 뒤에서는 접속 주소가 ALB 노드 주소라 고객이 노드별로 뭉침. 신뢰하는 프록시 홉 수만큼 X-Forwarded-For 오른쪽에서 센 주소를 씀(0이면 접속 주소)
    @Bean
    fun clientAddressKeyResolver(rateLimitProperties: RateLimitProperties): KeyResolver {
        val trustedProxyHops = rateLimitProperties.trustedProxyHops
        val remoteAddressResolver = if (trustedProxyHops == 0) {
            object : RemoteAddressResolver {}
        } else {
            XForwardedRemoteAddressResolver.maxTrustedIndex(trustedProxyHops)
        }
        return KeyResolver { exchange ->
            Mono.justOrEmpty(remoteAddressResolver.resolve(exchange)?.address?.hostAddress)
        }
    }
}
