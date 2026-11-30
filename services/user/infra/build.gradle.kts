plugins {
    id("commerce.infra")
    id("commerce.jpa")
}

dependencies {
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
}
