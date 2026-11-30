plugins {
    id("commerce.kotlin")
}

dependencies {
    implementation(project("${checkNotNull(parent).path}:core"))
    implementation(catalog.library("jackson-module-kotlin"))
}
