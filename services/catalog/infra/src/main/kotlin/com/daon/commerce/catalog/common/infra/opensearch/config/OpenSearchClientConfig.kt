package com.daon.commerce.catalog.common.infra.opensearch.config

import org.apache.hc.core5.http.HttpHost
import org.apache.hc.core5.util.Timeout
import org.opensearch.client.json.jackson3.JacksonJsonpMapper
import org.opensearch.client.opensearch.OpenSearchClient
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5Transport
import org.opensearch.client.transport.httpclient5.ApacheHttpClient5TransportBuilder
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class OpenSearchClientConfig {
    @Bean
    fun openSearchTransport(openSearchProperties: OpenSearchProperties): ApacheHttpClient5Transport {
        return ApacheHttpClient5TransportBuilder
            .builder(HttpHost.create(openSearchProperties.uri))
            .setMapper(JacksonJsonpMapper(openSearchObjectMapper()))
            .setConnectionConfigCallback { builder ->
                builder
                    .setConnectTimeout(Timeout.of(openSearchProperties.connectTimeout))
                    .setSocketTimeout(Timeout.of(openSearchProperties.responseTimeout))
            }
            .setRequestConfigCallback { builder ->
                builder.setResponseTimeout(Timeout.of(openSearchProperties.responseTimeout))
            }
            .build()
    }

    @Bean
    fun openSearchClient(openSearchTransport: ApacheHttpClient5Transport): OpenSearchClient {
        return OpenSearchClient(openSearchTransport)
    }
}
