plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project(":services:notification:core"))
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.tx)
    implementation(libs.jackson.module.kotlin)
}
