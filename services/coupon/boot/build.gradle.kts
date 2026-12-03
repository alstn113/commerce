plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(project(":services:coupon:api"))
    implementation(project(":services:coupon:worker"))
    implementation(libs.shedlock.provider.jdbc.template)
    implementation(libs.shedlock.spring)
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.boot.starter.validation)
}
