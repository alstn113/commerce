plugins {
    id("commerce.infra")
    id("commerce.jpa")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.resilience4j.spring.boot4)
    implementation(libs.spring.boot.starter.restclient)
    implementation(libs.caffeine)
    implementation(libs.micrometer.core)
    testImplementation(testFixtures(project(":services:display:core")))
}
