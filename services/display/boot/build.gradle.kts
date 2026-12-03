plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(project(":services:display:api"))
    implementation(project(":services:display:worker"))
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.boot.starter.validation)
    testImplementation(libs.spring.boot.starter.jdbc)
    testImplementation(libs.spring.boot.starter.data.redis)
    testImplementation(libs.resilience4j.spring.boot4)
    testImplementation(libs.micrometer.registry.prometheus)
}
