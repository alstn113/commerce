plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project(":services:user:core"))
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.tx)
    implementation(libs.jackson.module.kotlin)
}
