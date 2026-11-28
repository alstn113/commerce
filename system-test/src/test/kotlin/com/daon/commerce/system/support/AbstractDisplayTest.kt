package com.daon.commerce.system.support

import org.junit.jupiter.api.BeforeEach

abstract class AbstractDisplayTest {
    val displayApi by lazy { Http { DisplayEnv.url } }

    val displayDatabase by lazy { DisplayEnv.database }

    @BeforeEach
    fun clean() {
        DisplayEnv.app
        DataCleaner.clean(displayDatabase)
        DisplayEnv.flushRedis()
        TestClock.reset()
    }

    fun <T : Any> bean(type: Class<T>): T {
        return DisplayEnv.app.getBean(type)
    }
}
