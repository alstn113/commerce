plugins {
    kotlin("jvm") version "1.9.25" apply false
    kotlin("plugin.spring") version "1.9.25" apply false
    id("org.springframework.boot") version "3.5.3" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

subprojects {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.plugin.spring")
    apply(plugin = "org.springframework.boot")
    apply(plugin = "io.spring.dependency-management")

    repositories { mavenCentral() }

    extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
        jvmToolchain(17)
        compilerOptions { freeCompilerArgs.add("-Xjsr305=strict") }
    }

    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-web")
        "implementation"("org.springframework.boot:spring-boot-starter-jdbc")
        "implementation"("com.fasterxml.jackson.module:jackson-module-kotlin")
        "implementation"("org.jetbrains.kotlin:kotlin-reflect")
        "implementation"("org.flywaydb:flyway-core")
        "implementation"("org.flywaydb:flyway-mysql")
        "runtimeOnly"("com.mysql:mysql-connector-j")

        "testImplementation"("org.springframework.boot:spring-boot-starter-test")
        "testImplementation"("org.testcontainers:mysql")
        "testImplementation"("io.kotest:kotest-runner-junit5:5.9.1")
        "testImplementation"("io.kotest:kotest-assertions-core:5.9.1")
        "testImplementation"("io.mockk:mockk:1.13.17")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        systemProperty("api.version", "1.44")
    }
}

project(":order-service") {
    dependencies {
        "implementation"("org.springframework.kafka:spring-kafka")
        // 통합 테스트는 이 모듈에 모아 세 서비스를 같은 JVM에 각자 포트로 띄웁니다. 운영 코드는 HTTP·Kafka로만 말합니다.
        "testImplementation"(project(":coupon-service"))
        "testImplementation"(project(":notification-service"))
        "testImplementation"("org.testcontainers:kafka")
    }
}

project(":notification-service") {
    dependencies {
        "implementation"("org.springframework.kafka:spring-kafka")
    }
}
