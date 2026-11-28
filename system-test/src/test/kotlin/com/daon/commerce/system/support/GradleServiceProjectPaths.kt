package com.daon.commerce.system.support

internal fun gradleServiceProjectPaths(): Set<String> {
    val projectPaths = checkNotNull(System.getProperty("architecture.serviceProjectPaths")) {
        "서비스 프로젝트 경로는 Gradle의 :system-test:test로 전달합니다."
    }
    check(projectPaths.isNotBlank()) { "Gradle에서 서비스 프로젝트 경로를 하나도 받지 못했습니다." }
    return projectPaths.split(',').map { path -> path.removePrefix(":") }.toSet()
}
