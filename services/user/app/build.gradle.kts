plugins {
    id("commerce.app")
    id("commerce.integrationtest")
}

dependencies {
    implementation(libs.springdoc.openapi.starter.webmvc.api)
    implementation(libs.spring.boot.starter.security.oauth2.resource.server)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.tx)
    testImplementation(libs.spring.boot.starter.jdbc)
}
