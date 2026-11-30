plugins {
    id("commerce.infra")
    id("commerce.jpa")
}

dependencies {
    implementation(libs.resilience4j.spring.boot4)
    implementation(libs.micrometer.core)
}
