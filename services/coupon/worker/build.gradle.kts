plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project(":services:coupon:core"))
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.shedlock.spring)
    implementation(libs.jackson.module.kotlin)
}
