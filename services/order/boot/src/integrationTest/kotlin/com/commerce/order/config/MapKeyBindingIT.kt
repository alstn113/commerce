package com.commerce.order.config

import com.commerce.order.OrderIntegrationTest
import com.zaxxer.hikari.HikariDataSource
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.jpa.autoconfigure.JpaProperties
import org.springframework.boot.kafka.autoconfigure.KafkaProperties
import javax.sql.DataSource

// 왜: 점·밑줄·대문자가 든 맵 키("[enable.idempotence]" 등)가 잘리거나 소문자로 바뀌면 설정이 조용히 빠지므로 키 원문 그대로 묶이는지 본다
class MapKeyBindingIT : OrderIntegrationTest() {
    @Autowired lateinit var kafkaProperties: KafkaProperties

    @Autowired lateinit var jpaProperties: JpaProperties

    @Autowired lateinit var dataSource: DataSource

    @Test
    fun `대괄호로 감싼 맵 키는 점·밑줄·대문자를 그대로 둔 채 묶인다`() {
        kafkaProperties.producer.properties shouldContain ("enable.idempotence" to "true")
        kafkaProperties.producer.properties shouldContain ("max.block.ms" to "3000")
        jpaProperties.properties shouldContain ("hibernate.type.preferred_instant_jdbc_type" to "TIMESTAMP")
        (dataSource as HikariDataSource).dataSourceProperties.getProperty("socketTimeout") shouldBe "30000"
    }
}
