package com.commerce.order.config

import net.javacrumbs.shedlock.core.LockProvider
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock
import net.javacrumbs.shedlock.support.KeepAliveLockProvider
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.scheduling.annotation.EnableScheduling
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import javax.sql.DataSource

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT1M")
// 왜: 키가 빠진 외부 설정에서 배치가 조용히 꺼지지 않게 기본은 켬(시험만 false로 끔)
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true", matchIfMissing = true)
class SchedulingConfig {
    // 왜: 대사가 lockAtMostFor보다 길어져도 절반마다 잠금을 연장해 다른 인스턴스가 같은 구간을 다시 시작하지 못하게 함(노드가 죽으면 연장이 멈춰 lockAtMostFor 뒤 풀림)
    @Bean
    fun lockProvider(dataSource: DataSource): LockProvider {
        val extender = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "shedlock-keep-alive").apply { isDaemon = true }
        }
        val keepAlive = keepAliveLockProvider(dataSource, extender)
        return object : LockProvider by keepAlive, AutoCloseable {
            override fun close() {
                extender.shutdown()
            }
        }
    }

    fun keepAliveLockProvider(dataSource: DataSource, extender: ScheduledExecutorService): LockProvider {
        return KeepAliveLockProvider(databaseLockProvider(dataSource), extender)
    }

    // 왜: 앱 서버 시계가 아니라 DB 시계로 잠금 만료를 재서 서버끼리 시계가 달라도 같은 잠금을 두 대가 못 잡게 함
    fun databaseLockProvider(dataSource: DataSource): JdbcTemplateLockProvider {
        return JdbcTemplateLockProvider(
            JdbcTemplateLockProvider.Configuration
                .builder()
                .withJdbcTemplate(JdbcTemplate(dataSource))
                .usingDbTime()
                .build(),
        )
    }
}
