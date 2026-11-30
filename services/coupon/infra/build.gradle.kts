plugins {
    id("commerce.infra")
    id("commerce.jpa")
}

dependencies {
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.micrometer.core)
}
