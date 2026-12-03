package com.commerce.display.viewing.infra

import com.commerce.display.common.infra.clock.SystemMonotonicClock
import com.commerce.display.viewing.application.ViewingStatistics
import com.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import com.commerce.display.viewing.infra.cache.config.SnapshotCacheProperties
import com.commerce.display.viewing.infra.redis.RedisExhibitionSnapshotStore
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.ImportAutoConfiguration
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan

// 왜: 스냅샷 어댑터와 Redis 저장소만 띄움(JPA·Flyway 자동 구성은 켜지 않아 DB 없이 뜸)
@SpringBootConfiguration
@ImportAutoConfiguration(DataRedisAutoConfiguration::class, JacksonAutoConfiguration::class)
@EnableConfigurationProperties(SnapshotCacheProperties::class)
@ComponentScan(basePackageClasses = [LocalExhibitionSnapshotCache::class, RedisExhibitionSnapshotStore::class])
class DisplayInfraTestApplication {
    @Bean
    fun viewingStatistics(): ViewingStatistics {
        return ViewingStatistics(SystemMonotonicClock())
    }
}
