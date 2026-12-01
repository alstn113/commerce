plugins {
    id("commerce.infra")
    id("commerce.jpa")
    id("commerce.querydsl")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.resilience4j.spring.boot4)
    implementation(libs.micrometer.core)
}
