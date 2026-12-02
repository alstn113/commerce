package com.commerce.catalog.config

import com.commerce.catalog.search.application.SearchPolicy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class SearchConfig {
    @Bean
    fun searchPolicy(searchProperties: SearchProperties): SearchPolicy {
        return SearchPolicy(candidateMultiplier = searchProperties.candidateMultiplier)
    }
}
