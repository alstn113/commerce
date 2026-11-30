import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    id("commerce.kotlin")
    id("org.springframework.boot")
}

val service = checkNotNull(parent)

dependencies {
    implementation(project("${service.path}:core"))
    implementation(project("${service.path}:infra"))
    implementation(catalog.library("spring-boot-starter-webmvc"))
    implementation(catalog.library("spring-boot-starter-actuator"))
    runtimeOnly(catalog.library("micrometer-registry-prometheus"))
    implementation(catalog.library("jackson-module-kotlin"))
}

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("${service.name}-service.jar")
}
