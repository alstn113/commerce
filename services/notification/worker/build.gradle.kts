plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project(":services:notification:core"))
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.shedlock.spring)
    implementation(libs.jackson.module.kotlin)
}
