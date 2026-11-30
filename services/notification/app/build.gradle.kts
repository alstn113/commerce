plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.springdoc.openapi.starter.webmvc.api)
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    testImplementation(libs.spring.boot.starter.jdbc)
    testImplementation(libs.resilience4j.spring.boot4)
}
