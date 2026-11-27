package com.daon.commerce.system.support

import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.env.Environment

abstract class AbstractApiTest : AbstractIntegrationTest() {
    @Autowired lateinit var environment: Environment

    val orderApi by lazy { Http { "http://localhost:${environment.getProperty("local.server.port")}" } }
    val userApi by lazy { Http { Env.userUrl } }
    val notificationApi by lazy { Http { "http://localhost:${Env.notificationApp.webServer!!.port}" } }
}
