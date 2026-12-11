plugins {
    id("commerce.kotlin")
    `java-library`
}

dependencies {
    api(libs.spring.boot.starter.test)
    api(libs.testcontainers.mysql)
    api(libs.testcontainers.kafka)
    implementation(libs.jackson.dataformat.yaml)
    implementation(libs.openapi.request.validator.core)
    implementation(libs.rest.assured)
    // 쓰는 모듈만 JDBC·웹·Kafka·JWT를 들이고, 없는 모듈(catalog·gateway 등)의 시험에는 자동 설정이 따라붙지 않게 함
    compileOnly(libs.spring.boot.starter.jdbc)
    compileOnly(libs.spring.boot.starter.webmvc)
    compileOnly(libs.spring.boot.starter.kafka)
    compileOnly(libs.jackson.module.kotlin)
    compileOnly(libs.spring.security.oauth2.jose)
    compileOnly(libs.kotest.assertions.core)
}
