plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(catalog.library("spring-context"))
    implementation(catalog.library("spring-tx"))
    implementation(catalog.library("slf4j-api"))
}
