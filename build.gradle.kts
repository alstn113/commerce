import com.diffplug.gradle.spotless.SpotlessExtension
import com.linecorp.support.project.multi.recipe.configureByTypeHaving
import com.linecorp.support.project.multi.recipe.configureByTypePrefix
import io.spring.gradle.dependencymanagement.dsl.DependencyManagementExtension
import org.jetbrains.kotlin.allopen.gradle.AllOpenExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    alias(libs.plugins.build.recipe)
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kotlin.jpa) apply false
    alias(libs.plugins.kotlin.allopen) apply false
    alias(libs.plugins.ksp) apply false
}

val catalog = libs

val services = rootProject.subprojects
    .filter { subproject -> subproject.name == "app" && subproject.parent?.parent?.path == ":services" }
    .map { subproject -> subproject.parent!!.name }
    .filterNot { service -> service == "gateway" }

configureByTypePrefix("kotlin") {
    group = if (parent == rootProject || parent!!.parent == rootProject) "com.daon.commerce" else "com.daon.commerce.${parent!!.name}"

    apply(plugin = "org.jetbrains.kotlin.jvm")
    apply(plugin = "org.jetbrains.kotlin.plugin.spring")
    apply(plugin = "io.spring.dependency-management")
    apply(plugin = "com.diffplug.spotless")
    apply(plugin = "dev.detekt")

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

    extensions.configure<SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(catalog.versions.ktlint.get())
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint(catalog.versions.ktlint.get())
        }
    }

    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        baseline = rootProject.file("config/detekt/baseline/${path.removePrefix(":").replace(':', '-')}.xml")
    }

    tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
        exclude("**/build/**", "**/generated/**")
    }

    tasks.named("detekt") {
        enabled = false
        dependsOn("detektMain", "detektTest")
    }

    dependencies {
        "implementation"(catalog.kotlin.reflect)
        "testImplementation"(catalog.kotest.runner.junit5)
        "testImplementation"(catalog.kotest.assertions.core)
        "testImplementation"(catalog.mockk)
        "testRuntimeOnly"(catalog.junit.platform.launcher)
    }

    tasks.withType<Test> {
        useJUnitPlatform()
        systemProperty("api.version", "1.44")
        systemProperty("management.server.port", "-1")
        systemProperty("management.metrics.use-global-registry", "false")
    }
}

configureByTypeHaving("core") {
    dependencies {
        "implementation"(catalog.spring.context)
        "implementation"(catalog.spring.tx)
        "implementation"(catalog.slf4j.api)
    }
}

configureByTypeHaving("infra") {
    val service = parent!!.name

    dependencies {
        "implementation"(project(":services:$service:core"))
        "implementation"(catalog.jackson.module.kotlin)
    }
}

configureByTypeHaving("app") {
    apply(plugin = "org.springframework.boot")

    val service = parent!!.name

    dependencies {
        "implementation"(project(":services:$service:core"))
        "implementation"(project(":services:$service:infra"))
        "implementation"(catalog.spring.boot.starter.webmvc)
        "implementation"(catalog.spring.boot.starter.actuator)
        "runtimeOnly"(catalog.micrometer.registry.prometheus)
        "implementation"(catalog.jackson.module.kotlin)
    }

    tasks.named<BootJar>("bootJar") {
        archiveFileName.set("$service-service.jar")
    }
}

configureByTypeHaving("gateway") {
    apply(plugin = "org.springframework.boot")

    extensions.configure<DependencyManagementExtension> {
        imports {
            mavenBom(catalog.spring.cloud.bom.get().toString())
        }
    }

    dependencies {
        "implementation"(catalog.spring.cloud.starter.gateway.server.webflux)
        "implementation"(catalog.spring.cloud.starter.loadbalancer)
        "implementation"(catalog.spring.boot.starter.data.redis.reactive)
        "implementation"(catalog.spring.boot.starter.actuator)
        "runtimeOnly"(catalog.micrometer.registry.prometheus)
    }

    tasks.named<BootJar>("bootJar") {
        archiveFileName.set("${parent!!.name}-service.jar")
    }
}

configureByTypeHaving("jpa") {
    apply(plugin = "org.jetbrains.kotlin.plugin.jpa")
    apply(plugin = "org.jetbrains.kotlin.plugin.allopen")
    apply(plugin = "com.google.devtools.ksp")

    extensions.configure<AllOpenExtension> {
        annotation("jakarta.persistence.Entity")
        annotation("jakarta.persistence.MappedSuperclass")
        annotation("jakarta.persistence.Embeddable")
    }

    dependencies {
        "implementation"(catalog.spring.boot.starter.data.jpa)
        "implementation"(catalog.spring.boot.starter.flyway)
        "implementation"(catalog.flyway.mysql)
        "runtimeOnly"(catalog.mysql.connector.j)
        "implementation"(catalog.querydsl.jpa)
        "ksp"(catalog.querydsl.ksp.codegen)
    }
}

configureByTypeHaving("jdbc") {
    dependencies {
        "implementation"(catalog.spring.boot.starter.jdbc)
    }
}

configureByTypeHaving("kafka") {
    dependencies {
        "implementation"(catalog.spring.boot.starter.kafka)
    }
}

configureByTypeHaving("redis") {
    dependencies {
        "implementation"(catalog.spring.boot.starter.data.redis)
    }
}

configureByTypeHaving("resilience") {
    dependencies {
        "implementation"(catalog.resilience4j.spring.boot4)
    }
}

configureByTypeHaving("security") {
    dependencies {
        "implementation"(catalog.spring.boot.starter.security.oauth2.resource.server)
    }
}

configureByTypeHaving("validation") {
    dependencies {
        "implementation"(catalog.spring.boot.starter.validation)
    }
}

configureByTypeHaving("restclient") {
    dependencies {
        "implementation"(catalog.spring.boot.starter.restclient)
    }
}

configureByTypeHaving("opensearch") {
    dependencies {
        "implementation"(catalog.opensearch.java)
    }
}

configureByTypeHaving("metrics") {
    dependencies {
        "implementation"(catalog.micrometer.core)
    }
}

configureByTypeHaving("caffeine") {
    dependencies {
        "implementation"(catalog.caffeine)
    }
}

configureByTypeHaving("systemtest") {
    dependencies {
        services.forEach { service ->
            "testImplementation"(project(":services:$service:core"))
            "testImplementation"(project(":services:$service:infra"))
            "testImplementation"(project(":services:$service:app"))
        }
        "testImplementation"(catalog.spring.boot.starter.test)
        "testImplementation"(catalog.spring.boot.starter.webmvc)
        "testImplementation"(catalog.spring.boot.starter.jdbc)
        "testImplementation"(catalog.spring.boot.starter.data.jpa)
        "testImplementation"(catalog.spring.boot.starter.kafka)
        "testImplementation"(catalog.spring.boot.starter.data.redis)
        "testImplementation"(catalog.jackson.module.kotlin)
        "testImplementation"(catalog.archunit)
        "testImplementation"(catalog.spring.security.oauth2.jose)
        "testImplementation"(catalog.resilience4j.spring.boot4)
        "testImplementation"(catalog.micrometer.registry.prometheus)
        "testImplementation"(catalog.testcontainers.mysql)
        "testImplementation"(catalog.testcontainers.kafka)
        "testImplementation"(catalog.opensearch.java)
    }

    val testSourceSet = the<SourceSetContainer>()["test"]
    val gatewayJar = project(":services:gateway:app").tasks.named<BootJar>("bootJar")
    val serviceProjectPaths = rootProject.subprojects.map { subproject -> subproject.path }
        .filter { path -> path.startsWith(":services:") && !path.startsWith(":services:gateway") }
        .map { path -> path.removePrefix(":services") }
        .sorted()
        .joinToString(",")
    val moduleDirectories = rootProject.subprojects
        .filter { subproject -> subproject.childProjects.isEmpty() }
        .map { subproject -> subproject.projectDir.relativeTo(rootProject.projectDir).invariantSeparatorsPath }
        .sorted()
        .joinToString(",")

    tasks.named<Test>("test") {
        exclude("com/daon/commerce/e2e/**")
        maxHeapSize = "1g"
        inputs.property("architecture.serviceProjectPaths", serviceProjectPaths)
        systemProperty("architecture.serviceProjectPaths", serviceProjectPaths)
        inputs.property("architecture.moduleDirectories", moduleDirectories)
        systemProperty("architecture.moduleDirectories", moduleDirectories)
    }

    val e2e =
        tasks.register<Test>("e2eTest") {
            description = "gateway와 주문 2대·쿠폰·알림·사용자 서비스를 띄워 gateway 앞문으로만 흐름을 확인"
            group = "verification"
            testClassesDirs = testSourceSet.output.classesDirs
            classpath = testSourceSet.runtimeClasspath
            include("com/daon/commerce/e2e/**")
            maxHeapSize = "1g"
            dependsOn(gatewayJar)
            inputs.file(gatewayJar.flatMap { jar -> jar.archiveFile })
            systemProperty("gateway.jar", gatewayJar.get().archiveFile.get().asFile.path)
            shouldRunAfter("test")
        }

    tasks.named("check") {
        dependsOn(e2e)
    }
}
