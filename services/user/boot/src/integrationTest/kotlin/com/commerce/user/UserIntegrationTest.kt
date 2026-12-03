package com.commerce.user

import com.commerce.support.ApiContract
import com.commerce.support.Containers
import com.commerce.support.DataCleaner
import com.commerce.support.Http
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.core.env.Environment
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(
    classes = [UserApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
@ActiveProfiles("test")
abstract class UserIntegrationTest {
    @Autowired lateinit var userDatabase: JdbcClient

    @Autowired lateinit var environment: Environment

    val userApi by lazy {
        Http(contract = ApiContract.of("user")) { "http://localhost:${environment.getProperty("local.server.port")}" }
    }

    @BeforeEach
    open fun clean() {
        DataCleaner.clean(userDatabase)
    }

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { Containers.mysql.jdbcUrl }
            registry.add("spring.datasource.username") { Containers.mysql.username }
            registry.add("spring.datasource.password") { Containers.mysql.password }
        }
    }
}
