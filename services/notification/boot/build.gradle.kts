plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(project(":services:notification:api"))
    implementation(project(":services:notification:worker"))
    implementation(libs.shedlock.provider.jdbc.template)
    implementation(libs.shedlock.spring)
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.data.redis)
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    testImplementation(libs.resilience4j.spring.boot4)
}
