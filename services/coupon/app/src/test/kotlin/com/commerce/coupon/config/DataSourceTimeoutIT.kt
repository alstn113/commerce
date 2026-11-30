package com.commerce.coupon.config

import com.commerce.coupon.CouponIntegrationTest
import com.zaxxer.hikari.HikariDataSource
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import javax.sql.DataSource

class DataSourceTimeoutIT : CouponIntegrationTest() {
    @Autowired lateinit var dataSource: DataSource

    @Test
    fun `커넥션 대기는 3초, 소켓 읽기는 30초에서 끊는다`() {
        dataSource.unwrap(HikariDataSource::class.java).connectionTimeout shouldBe 3_000L

        dataSource.connection.use { connection -> connection.networkTimeout shouldBe 30_000 }
    }
}
