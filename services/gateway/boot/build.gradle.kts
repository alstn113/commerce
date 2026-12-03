plugins {
    id("commerce.gateway")
    id("commerce.integrationtest")
}

dependencies {
    testImplementation(libs.jackson.module.kotlin)
}
