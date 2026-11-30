plugins {
    id("commerce.app")
}

dependencies {
    implementation(libs.spring.boot.starter.kafka)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
}
