plugins {
    id("org.jetbrains.kotlin.plugin.jpa")
    id("org.jetbrains.kotlin.plugin.allopen")
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

dependencies {
    "implementation"(catalog.library("spring-boot-starter-data-jpa"))
    "implementation"(catalog.library("spring-boot-starter-flyway"))
    "implementation"(catalog.library("flyway-mysql"))
    "runtimeOnly"(catalog.library("mysql-connector-j"))
}
