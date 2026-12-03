plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project(":services:display:core"))
    implementation(libs.spring.context)
}
