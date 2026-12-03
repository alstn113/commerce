plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project(":services:display:core"))
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.jackson.module.kotlin)
}
