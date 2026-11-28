package com.daon.commerce.display.viewing.infra.redis

import org.springframework.core.io.ClassPathResource
import org.springframework.data.redis.core.script.DefaultRedisScript

object DisplayLuaScripts {
    val saveExhibition = script("save-exhibition", String::class.java)

    private fun <T : Any> script(name: String, resultType: Class<T>): DefaultRedisScript<T> {
        val script = DefaultRedisScript<T>()
        script.setLocation(ClassPathResource("lua/display/$name.lua", DisplayLuaScripts::class.java.classLoader))
        script.setResultType(resultType)
        return script
    }
}
