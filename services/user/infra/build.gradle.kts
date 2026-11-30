plugins {
    id("commerce.infra")
    id("commerce.jpa")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
}
