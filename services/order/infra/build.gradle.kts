plugins {
    id("commerce.infra")
    id("commerce.jpa")
}

dependencies {
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.resilience4j.spring.boot4)
    implementation(libs.spring.boot.starter.restclient)
    implementation(libs.micrometer.core)
}
