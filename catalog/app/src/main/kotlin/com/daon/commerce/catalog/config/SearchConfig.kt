package com.daon.commerce.catalog.config

import com.daon.commerce.catalog.search.application.SearchPolicy
import com.daon.commerce.catalog.search.application.port.CursorSignerPort
import com.daon.commerce.catalog.search.infra.cursor.HmacCursorSigner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class SearchConfig {
    @Bean
    fun searchPolicy(searchProperties: SearchProperties): SearchPolicy {
        return SearchPolicy(candidateMultiplier = searchProperties.candidateMultiplier)
    }

    @Bean
    fun cursorSignerPort(internalServiceProperties: InternalServiceProperties): CursorSignerPort {
        return HmacCursorSigner(internalServiceProperties.internalServiceToken)
    }
}
