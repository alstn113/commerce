plugins {
    id("commerce.core")
    `java-test-fixtures`
}

dependencies {
    implementation(libs.resilience4j.bulkhead)
}
