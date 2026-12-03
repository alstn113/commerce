import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.spring")
    id("io.spring.dependency-management")
    id("com.diffplug.spotless")
    id("dev.detekt")
}

val parentProject = checkNotNull(parent)
group = if (parentProject == rootProject || parentProject.parent == rootProject) {
    "com.commerce"
} else {
    "com.commerce.${parentProject.name}"
}

dependencyManagement {
    imports {
        mavenBom(catalog.library("spring-boot-bom").get().toString())
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_25
        freeCompilerArgs.addAll(
            "-Xjsr305=strict",
            "-Xannotation-default-target=param-property",
        )
    }
}

spotless {
    kotlin {
        target("src/**/*.kt")
        ktlint(catalog.version("ktlint"))
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktlint(catalog.version("ktlint"))
    }
}

detekt {
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
}

tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    exclude("**/build/**", "**/generated/**")
}

tasks.named("detekt") {
    enabled = false
    // 왜: testFixtures·integrationTest 소스 세트도 같은 규칙으로 보게 소스 세트별 작업을 모두 묶음
    dependsOn(
        tasks.withType<dev.detekt.gradle.Detekt>().matching { task ->
            task.name != "detekt" && !task.name.endsWith("SourceSet")
        },
    )
}

dependencies {
    implementation(catalog.library("kotlin-reflect"))
    testImplementation(catalog.library("kotest-runner-junit5"))
    testImplementation(catalog.library("kotest-assertions-core"))
    testImplementation(catalog.library("mockk"))
    testRuntimeOnly(catalog.library("junit-platform-launcher"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("api.version", "1.44")
    systemProperty("management.server.port", "-1")
    systemProperty("management.metrics.use-global-registry", "false")
}
