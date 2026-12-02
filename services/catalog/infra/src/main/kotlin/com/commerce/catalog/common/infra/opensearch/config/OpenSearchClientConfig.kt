package com.commerce.catalog.common.infra.opensearch.config

import org.apache.hc.core5.http.HttpHost
import org.apache.hc.core5.reactor.IOReactorConfig
import org.apache.hc.core5.util.Timeout
import org.opensearch.client.json.jackson3.JacksonJsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Transport
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class OpenSearchClientConfig {
    @Bean
    fun openSearchTransport(openSearchProperties: OpenSearchProperties): ApacheHttpClient5Transport {
        return ApacheHttpClient5TransportBuilder
            .builder(HttpHost.create(openSearchProperties.uri))
            .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
            .setHttpClientConfigCallback { builder ->
                builder.setIOReactorConfig(IOReactorConfig.custom().setSelectInterval(SELECT_INTERVAL).build())
            }.setConnectionConfigCallback { builder ->
                builder
                    .setConnectTimeout(Timeout.of(openSearchProperties.connectTimeout))
                    .setSocketTimeout(Timeout.of(openSearchProperties.responseTimeout))
            }.setRequestConfigCallback { builder ->
                builder.setResponseTimeout(Timeout.of(openSearchProperties.responseTimeout))
            }.build()
    }

    @Bean
    fun openSearchClient(openSearchTransport: ApacheHttpClient5Transport): OpenSearchClient {
        return OpenSearchClient(openSearchTransport)
    }

    companion object {
        // 왜: 응답 제한은 반응기가 이 주기로 깨어날 때만 확인돼 기본 1초면 검색 제한 250ms가 1초 뒤에야 실패로 처리됨
        private val SELECT_INTERVAL: Timeout = Timeout.ofMilliseconds(50)
    }
}
