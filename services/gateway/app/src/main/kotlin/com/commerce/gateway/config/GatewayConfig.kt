package com.commerce.gateway.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver
import org.springframework.cloud.gateway.support.ipresolver.RemoteAddressResolver
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import reactor.core.publisher.Mono

@Configuration
class GatewayConfig {
    // 왜: ALB 뒤에서는 접속 주소가 ALB라 모든 클라이언트가 한 키로 뭉침. 신뢰하는 프록시 수(홉)만큼 X-Forwarded-For 오른쪽에서 센 주소를 씀(0이면 접속 주소)
    @Bean
    fun clientAddressKeyResolver(
        @Value("\${commerce.rate-limit.trusted-proxy-hops:0}") trustedProxyHops: Int,
    ): KeyResolver {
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
