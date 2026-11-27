package com.daon.commerce.catalog.ranking.infra.redis

import org.springframework.core.io.ClassPathResource
import org.springframework.data.redis.core.script.DefaultRedisScript

object LuaScripts {
    val apply = script("apply", String::class.java)
    val buildTop = script("build-top", List::class.java)
    val releaseLock = script("release-lock", Long::class.javaObjectType)
    val saveSnapshot = script("save-snapshot", String::class.java)
    val rebuildBegin = script("rebuild-begin", Long::class.javaObjectType)
    val rebuildAdd = script("rebuild-add", Long::class.javaObjectType)
    val rebuildPublish = script("rebuild-publish", String::class.java)
    val rebuildDiscard = script("rebuild-discard", Long::class.javaObjectType)

    private fun <T : Any> script(
        name: String,
        resultType: Class<T>,
    ): DefaultRedisScript<T> {
        val script = DefaultRedisScript<T>()
        script.setLocation(ClassPathResource("lua/catalog/ranking/$name.lua"))
        script.setResultType(resultType)
        return script
    }
}
