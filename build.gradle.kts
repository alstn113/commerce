import io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.kotlin.jpa) apply false
    alias(libs.plugins.kotlin.allopen) apply false
    alias(libs.plugins.ksp) apply false
}

val catalog = libs

@Suppress("UNCHECKED_CAST")
val projectFlags = gradle.extra["projectFlags"] as Map<String, Set<String>>

fun Project.flags(): Set<String> = projectFlags[path] ?: emptySet()

fun projectsWithFlags(vararg flags: String): List<Project> =
    subprojects.filter { project ->
        project.flags().containsAll(flags.toList())
    }

val services = listOf("order", "coupon", "notification", "user")

configure(projectsWithFlags("kotlin")) {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.plugin.spring")
    apply(plugin = "io.spring.dependency-management")
    apply(plugin = "com.diffplug.spotless")

    repositories {
        mavenCentral()
    }

    extensions.configure<DependencyManagementExtension> {
        imports {
            mavenBom(catalog.spring.boot.bom.get().toString())
        }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(25)
        }
    }

    extensions.configure<KotlinJvmProjectExtension> {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_25
            freeCompilerArgs.addAll(
                "-Xjsr305=strict",
                "-Xannotation-default-target=param-property",
            )
        }
    }

    extensions.configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(catalog.versions.ktlint.get())
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint(catalog.versions.ktlint.get())
        }
    }

    dependencies {
        "implementation"("org.jetbrains.kotlin:kotlin-reflect")
        "testImplementation"(catalog.kotest.runner.junit5)
        "testImplementation"(catalog.kotest.assertions.core)
        "testImplementation"(catalog.mockk)
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        systemProperty("api.version", "1.44")
    }
}

configure(projectsWithFlags("core")) {
    dependencies {
        "implementation"("org.springframework:spring-context")
        "implementation"("org.springframework:spring-tx")
        "implementation"("org.slf4j:slf4j-api")
    }
}

configure(projectsWithFlags("infra")) {
    val service = parent!!.name

    dependencies {
        "implementation"(project(":$service:core"))
        "implementation"("org.springframework.boot:spring-boot-starter-jdbc")
        "implementation"("org.springframework.boot:spring-boot-starter-flyway")
        "implementation"("tools.jackson.module:jackson-module-kotlin")
        "implementation"("org.flywaydb:flyway-mysql")
        "runtimeOnly"("com.mysql:mysql-connector-j")
    }
}

configure(projectsWithFlags("app")) {
    apply(plugin = "org.springframework.boot")

    val service = parent!!.name

    dependencies {
        "implementation"(project(":$service:core"))
        "implementation"(project(":$service:infra"))
        "implementation"("org.springframework.boot:spring-boot-starter-webmvc")
        "implementation"("org.springframework.boot:spring-boot-starter-jdbc")
        "implementation"("org.springframework.boot:spring-boot-starter-flyway")
        "implementation"("tools.jackson.module:jackson-module-kotlin")
    }

    tasks.named<BootJar>("bootJar") {
        archiveFileName.set("$service-service.jar")
    }
}

configure(projectsWithFlags("jpa")) {
    apply(plugin = "org.jetbrains.kotlin.plugin.jpa")
    apply(plugin = "org.jetbrains.kotlin.plugin.allopen")
    apply(plugin = "com.google.devtools.ksp")

    extensions.configure<org.jetbrains.kotlin.allopen.gradle.AllOpenExtension> {
        annotation("jakarta.persistence.Entity")
        annotation("jakarta.persistence.MappedSuperclass")
        annotation("jakarta.persistence.Embeddable")
    }

    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-data-jpa")
        "implementation"(catalog.querydsl.jpa)
        "ksp"(catalog.querydsl.ksp.codegen)
    }
}

configure(projectsWithFlags("kafka")) {
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-kafka")
    }
}

configure(projectsWithFlags("redis")) {
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-data-redis")
    }
}

configure(projectsWithFlags("resilience")) {
    dependencies {
        "implementation"(catalog.resilience4j.spring.boot4)
    }
}

configure(projectsWithFlags("security")) {
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    }
}

configure(projectsWithFlags("validation")) {
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-validation")
    }
}

project(":order:infra") {
    dependencies {
        "implementation"("org.springframework.boot:spring-boot-starter-restclient")
    }
}

configure(projectsWithFlags("system-test")) {
    dependencies {
        services.forEach { service ->
            "testImplementation"(project(":$service:core"))
            "testImplementation"(project(":$service:infra"))
            "testImplementation"(project(":$service:app"))
        }
        "testImplementation"("org.springframework.boot:spring-boot-starter-test")
        "testImplementation"("org.springframework.boot:spring-boot-starter-webmvc")
        "testImplementation"("org.springframework.boot:spring-boot-starter-jdbc")
        "testImplementation"("org.springframework.boot:spring-boot-starter-flyway")
        "testImplementation"("org.springframework.boot:spring-boot-starter-kafka")
        "testImplementation"("org.springframework.boot:spring-boot-starter-data-redis")
        "testImplementation"("org.springframework.boot:spring-boot-starter-restclient")
        "testImplementation"("tools.jackson.module:jackson-module-kotlin")
        "testImplementation"(catalog.archunit)
        "testImplementation"(catalog.spring.security.oauth2.jose)
        "testImplementation"(catalog.resilience4j.spring.boot4)
        "testImplementation"("org.testcontainers:testcontainers-mysql")
        "testImplementation"("org.testcontainers:testcontainers-kafka")
        "testRuntimeOnly"("com.mysql:mysql-connector-j")
    }

    val testSourceSet = the<SourceSetContainer>()["test"]

    tasks.named<Test>("test") {
        exclude("commerce/e2e/**")
        maxHeapSize = "1g"
    }

    val e2e =
        tasks.register<Test>("e2eTest") {
            description = "주문 2대·쿠폰·알림·사용자 서비스를 띄워 HTTP로만 흐름을 확인"
            group = "verification"
            testClassesDirs = testSourceSet.output.classesDirs
            classpath = testSourceSet.runtimeClasspath
            include("commerce/e2e/**")
            maxHeapSize = "1g"
            shouldRunAfter("test")
        }

    tasks.named("check") {
        dependsOn(e2e)
    }
}
