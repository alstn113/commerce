package com.daon.commerce.system.support

import com.daon.commerce.catalog.CatalogApplication
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.support.GenericApplicationContext
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.util.UUID

object RankingEnv {
    private const val ORDER_EVENT_PARTITIONS = 3
    private const val REFRESH_LOCK_TTL = "1s"
    private const val REFRESH_ATTEMPT_GAP = "100ms"
    private const val LOCAL_TTL = "100ms"

    val orderStub = OrderRankingStub()

    val consumerGroup = "catalog-ranking-it-${UUID.randomUUID()}"

    val app: ServletWebServerApplicationContext by lazy {
        Env.kafka
        val context = SpringApplicationBuilder(CatalogApplication::class.java)
            .properties("spring.config.name=catalog")
            .profiles(Env.TEST_PROFILE)
            .initializers(
                ApplicationContextInitializer<GenericApplicationContext> { applicationContext ->
                    applicationContext.beanFactory.registerSingleton("clock", TestClock)
                },
            ).run(
                "--server.port=0",
                "--commerce.jobs-enabled=false",
                "--catalog.opensearch.uri=http://localhost:1",
                "--spring.kafka.bootstrap-servers=${Env.kafka.bootstrapServers}",
                "--spring.data.redis.host=${CatalogEnv.rankingRedis.host}",
                "--spring.data.redis.port=${CatalogEnv.rankingRedis.getMappedPort(
                    CatalogContainers.RANKING_REDIS_PORT,
                )}",
                "--catalog.ranking.consumer-group=$consumerGroup",
                "--catalog.indexing.auto-startup=false",
                "--catalog.ranking.order.base-url=${orderStub.url}",
                "--catalog.ranking.refresh-lock-ttl=$REFRESH_LOCK_TTL",
                "--catalog.ranking.refresh-attempt-gap=$REFRESH_ATTEMPT_GAP",
                "--catalog.ranking.popular.local-ttl=$LOCAL_TTL",
            ) as ServletWebServerApplicationContext
        Env.awaitAssignedPartitions(context.getBean(KafkaListenerEndpointRegistry::class.java), ORDER_EVENT_PARTITIONS)
        context
    }

    val url: String by lazy { "http://localhost:${app.webServer!!.port}" }

    fun flushRedis() {
        CatalogEnv.flushRankingRedis()
    }
}
