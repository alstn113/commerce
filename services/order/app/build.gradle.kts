plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.shedlock.provider.jdbc.template)
    implementation(libs.shedlock.spring)
    implementation(libs.springdoc.openapi.starter.webmvc.api)
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.boot.starter.validation)
    testImplementation(libs.spring.boot.starter.data.jpa)
    testImplementation(libs.resilience4j.spring.boot4)
    testImplementation(libs.micrometer.registry.prometheus)
}
