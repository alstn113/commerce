package com.commerce.catalog.config

import com.commerce.catalog.indexing.application.IndexingPolicy
import com.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class IndexingConfig {
    @Bean
    fun indexingPolicy(indexingProperties: IndexingProperties): IndexingPolicy {
        return IndexingPolicy(
            scanPageSize = indexingProperties.scanPageSize,
            retainedOldIndexes = indexingProperties.retainedOldIndexes,
            staleBuildingAfter = indexingProperties.staleBuildingAfter,
            reindexTargetPropagation = indexingProperties.reindexTargetCacheTtl.multipliedBy(2),
        )
    }
}
