import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType

internal val Project.catalog: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.library(alias: String): Provider<MinimalExternalModuleDependency> {
    return findLibrary(alias).orElseThrow { IllegalArgumentException("버전 카탈로그에 $alias 가 없습니다") }
}

internal fun VersionCatalog.version(alias: String): String {
    return findVersion(alias).orElseThrow { IllegalArgumentException("버전 카탈로그에 $alias 버전이 없습니다") }.requiredVersion
}
