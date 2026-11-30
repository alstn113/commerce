package com.commerce.support

import org.testcontainers.containers.GenericContainer
import org.testcontainers.kafka.KafkaContainer
import org.testcontainers.mysql.MySQLContainer

object Containers {
    const val VALKEY_PORT = 6379

    val mysql: MySQLContainer by lazy {
        MySQLContainer(Images.mysql)
            .withDatabaseName("test_db")
            .withUsername("root")
            .withPassword("root")
            .withUrlParam("connectionTimeZone", "UTC")
            .withUrlParam("forceConnectionTimeZoneToSession", "true")
            .also { container -> container.start() }
    }

    val kafka: KafkaContainer by lazy {
        KafkaContainer(Images.kafka).also { container -> container.start() }
    }

    val valkey: GenericContainer<*> by lazy {
        GenericContainer(Images.valkey)
            .withExposedPorts(VALKEY_PORT)
            .also { container -> container.start() }
    }
}
