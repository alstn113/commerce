plugins {
    id("com.google.devtools.ksp")
}

dependencies {
    "implementation"(catalog.library("querydsl-jpa"))
    "ksp"(catalog.library("querydsl-ksp-codegen"))
}
