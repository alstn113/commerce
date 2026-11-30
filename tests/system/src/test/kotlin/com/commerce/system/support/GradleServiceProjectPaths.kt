package com.commerce.system.support

import java.nio.file.Path
import kotlin.io.path.exists

internal fun gradleServiceProjectPaths(): Set<String> {
    val projectPaths = checkNotNull(System.getProperty("architecture.serviceProjectPaths")) {
        "서비스 프로젝트 경로는 Gradle의 :tests:system:test로 전달합니다."
    }
    check(projectPaths.isNotBlank()) { "Gradle에서 서비스 프로젝트 경로를 하나도 받지 못했습니다." }
    return projectPaths.split(',').map { path -> path.removePrefix(":") }.toSet()
}

internal fun gradleModuleDirectories(): List<String> {
    val moduleDirectories = checkNotNull(System.getProperty("architecture.moduleDirectories")) {
        "모듈 디렉터리 목록은 Gradle의 :tests:system:test로 전달합니다."
    }
    check(moduleDirectories.isNotBlank()) { "Gradle에서 모듈 디렉터리를 하나도 받지 못했습니다." }
    return moduleDirectories.split(',')
}

internal fun gradleModuleClassDirectories(): List<Path> {
    val classDirectories = checkNotNull(System.getProperty("architecture.moduleClassDirectories")) {
        "모듈 클래스 디렉터리는 Gradle의 :tests:system:test로 전달합니다."
    }
    check(classDirectories.isNotBlank()) { "Gradle에서 모듈 클래스 디렉터리를 하나도 받지 못했습니다." }
    return classDirectories
        .split(',')
        .map { directory ->
            Path.of(directory)
        }.filter { directory -> directory.exists() }
}
