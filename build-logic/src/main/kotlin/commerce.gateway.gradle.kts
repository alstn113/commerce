import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    id("commerce.kotlin")
    id("org.springframework.boot")
}

dependencyManagement {
    imports {
        mavenBom(catalog.library("spring-cloud-bom").get().toString())
    }
}

dependencies {
    implementation(catalog.library("spring-cloud-starter-gateway-server-webflux"))
    implementation(catalog.library("spring-cloud-starter-loadbalancer"))
    implementation(catalog.library("spring-boot-starter-data-redis-reactive"))
    implementation(catalog.library("spring-boot-starter-actuator"))
    runtimeOnly(catalog.library("micrometer-registry-prometheus"))
}

tasks.named<BootJar>("bootJar") {
    archiveFileName.set("${checkNotNull(parent).name}-service.jar")
}
