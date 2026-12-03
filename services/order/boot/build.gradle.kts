plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(project(":services:order:api"))
    implementation(project(":services:order:worker"))
    implementation(libs.shedlock.provider.jdbc.template)
    implementation(libs.shedlock.spring)
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.boot.starter.validation)
    testImplementation(testFixtures(project(":services:order:core")))
    testImplementation(libs.spring.boot.starter.data.jpa)
    testImplementation(libs.resilience4j.spring.boot4)
    testImplementation(libs.micrometer.registry.prometheus)
}
