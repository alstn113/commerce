package com.daon.commerce.catalog.config

import com.daon.commerce.catalog.search.application.SearchPolicy
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class SearchConfig {
    @Bean
    fun searchPolicy(searchProperties: SearchProperties): SearchPolicy {
        return SearchPolicy(candidateMultiplier = searchProperties.candidateMultiplier)
    }
}
