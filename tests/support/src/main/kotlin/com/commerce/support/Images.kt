package com.commerce.support

import java.io.File
import java.util.Properties

object Images {
    private val properties = Properties().also { loaded ->
        val path = checkNotNull(System.getProperty("images.file")) {
            "images.file 시스템 속성이 없습니다(commerce.integrationtest가 Gradle test 작업에 넣음)"
        }
        File(path).reader(Charsets.UTF_8).use { reader -> loaded.load(reader) }
    }

    val mysql = imageOf("MYSQL_IMAGE")

    val kafka = imageOf("KAFKA_IMAGE")

    val valkey = imageOf("VALKEY_IMAGE")

    val openSearch = imageOf("OPENSEARCH_IMAGE")

    fun versionOf(image: String): String {
        return image.substringAfterLast(':').substringBefore('-')
    }

    private fun imageOf(key: String): String {
        return checkNotNull(properties.getProperty(key)) { "tests/images.properties에 $key 가 없습니다" }
    }
}
