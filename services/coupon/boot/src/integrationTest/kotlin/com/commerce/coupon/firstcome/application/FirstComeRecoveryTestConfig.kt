package com.commerce.coupon.firstcome.application

import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.PendingIssueRequest
import com.commerce.coupon.firstcome.infra.kafka.KafkaIssueRequestPublisher
import com.commerce.coupon.firstcome.infra.redis.RedisIssueRequestOutbox
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

@TestConfiguration
class FirstComeRecoveryTestConfig {
    @Bean
    fun firstComeRecoveryFaults(): FirstComeRecoveryFaults {
        return FirstComeRecoveryFaults()
    }

    @Bean
    @Primary
    fun issuePublisher(publisher: KafkaIssueRequestPublisher, faults: FirstComeRecoveryFaults): IssueRequestPublisher {
        return object : IssueRequestPublisher {
            override fun publish(command: IssueFirstComeCommand) {
                publisher.publish(command)
                check(!faults.loseNextKafkaAck.getAndSet(false)) { "Kafka ACK 유실" }
            }
        }
    }

    @Bean
    @Primary
    fun issueOutbox(outbox: RedisIssueRequestOutbox, faults: FirstComeRecoveryFaults): IssueRequestOutbox {
        return object : IssueRequestOutbox by outbox {
            override fun remove(request: PendingIssueRequest) {
                check(!faults.failNextCleanup.getAndSet(false)) { "Valkey 정리 실패" }
                outbox.remove(request)
            }
        }
    }
}
