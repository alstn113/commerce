plugins {
    id("commerce.infra")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.resilience4j.spring.boot4)
    implementation(libs.spring.boot.starter.restclient)
    implementation(libs.opensearch.java)
    implementation(libs.caffeine)
    implementation(libs.shedlock.provider.redis.spring)
    implementation(libs.micrometer.core)
}
