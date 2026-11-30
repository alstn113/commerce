package com.daon.commerce.catalog.config

import com.daon.commerce.catalog.indexing.application.IndexingPolicy
import com.daon.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class IndexingConfig {
    @Bean
    fun indexingPolicy(indexingProperties: IndexingProperties): IndexingPolicy {
        return IndexingPolicy(
            scanPageSize = indexingProperties.scanPageSize,
            retainedOldIndexes = indexingProperties.retainedOldIndexes,
            staleBuildingAfter = indexingProperties.staleBuildingAfter,
        )
    }
}
