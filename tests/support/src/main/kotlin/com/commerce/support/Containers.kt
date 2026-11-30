package com.commerce.support

import org.testcontainers.mysql.MySQLContainer

object Containers {
    val mysql: MySQLContainer by lazy {
        MySQLContainer(Images.mysql)
            .withDatabaseName("test_db")
            .withUsername("root")
            .withPassword("root")
            .withUrlParam("connectionTimeZone", "UTC")
            .withUrlParam("forceConnectionTimeZoneToSession", "true")
            .also { container -> container.start() }
    }
}
