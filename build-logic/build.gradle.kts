plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(plugin(libs.plugins.kotlin.jvm))
    implementation(plugin(libs.plugins.kotlin.spring))
    implementation(plugin(libs.plugins.kotlin.jpa))
    implementation(plugin(libs.plugins.kotlin.allopen))
    implementation(plugin(libs.plugins.ksp))
    implementation(plugin(libs.plugins.spring.boot))
    implementation(plugin(libs.plugins.spring.dependency.management))
    implementation(plugin(libs.plugins.spotless))
    implementation(plugin(libs.plugins.detekt))
}

// 왜: convention 스크립트의 plugins {}는 버전을 못 쓰므로 플러그인 marker 좌표로 classpath에 올림(Gradle 문서 권장 형식)
fun plugin(plugin: Provider<PluginDependency>): Provider<String> {
    return plugin.map { dependency -> "${dependency.pluginId}:${dependency.pluginId}.gradle.plugin:${dependency.version}" }
}
