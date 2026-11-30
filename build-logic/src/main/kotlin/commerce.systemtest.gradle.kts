import org.springframework.boot.gradle.tasks.bundling.BootJar

plugins {
    id("commerce.kotlin")
}

val gatewayPath = ":services:gateway:app"
val allApps = rootProject.subprojects
    .filter { subproject -> subproject.name == "app" && subproject.parent?.parent?.path == ":services" }
val serviceApps = allApps.filterNot { subproject -> subproject.path == gatewayPath }
val services = serviceApps.map { app -> checkNotNull(app.parent) }

allApps.forEach { app -> evaluationDependsOn(app.path) }

dependencies {
    services.forEach { service ->
        testImplementation(project("${service.path}:core"))
        testImplementation(project("${service.path}:infra"))
        testImplementation(project("${service.path}:app"))
    }
    testImplementation(project(":tests:support"))
    testImplementation(catalog.library("spring-boot-starter-test"))
    testImplementation(catalog.library("spring-boot-starter-webmvc"))
    testImplementation(catalog.library("spring-boot-starter-jdbc"))
    testImplementation(catalog.library("spring-boot-starter-data-jpa"))
    testImplementation(catalog.library("spring-boot-starter-kafka"))
    testImplementation(catalog.library("spring-boot-starter-data-redis"))
    testImplementation(catalog.library("jackson-module-kotlin"))
    testImplementation(catalog.library("archunit"))
    testImplementation(catalog.library("spring-security-oauth2-jose"))
    testImplementation(catalog.library("resilience4j-spring-boot4"))
    testImplementation(catalog.library("micrometer-registry-prometheus"))
    testImplementation(catalog.library("testcontainers-mysql"))
    testImplementation(catalog.library("testcontainers-kafka"))
    testImplementation(catalog.library("opensearch-java"))
    testImplementation(catalog.library("json-schema-validator"))
}

val testSourceSet = sourceSets["test"]
val serviceProjectPaths = rootProject.subprojects
    .map { subproject -> subproject.path }
    .filter { path -> path.startsWith(":services:") && !path.startsWith(":services:gateway") }
    .map { path -> path.removePrefix(":services") }
    .sorted()
    .joinToString(",")
val imagesFile = rootProject.layout.projectDirectory.file("tests/images.properties")
val apiDocumentDirectory = rootProject.layout.projectDirectory.dir("docs/api")
val openApiUpdate = providers.gradleProperty("openapi.update").orElse("false")
val moduleDirectories = rootProject.subprojects
    .filter { subproject -> subproject.childProjects.isEmpty() }
    .map { subproject -> subproject.projectDir.relativeTo(rootProject.projectDir).invariantSeparatorsPath }
    .sorted()
    .joinToString(",")

tasks.withType<Test>().configureEach {
    inputs.file(imagesFile)
    systemProperty("images.file", imagesFile.asFile.path)
}

tasks.named<Test>("test") {
    exclude("com/commerce/e2e/**")
    maxHeapSize = "1g"
    inputs.property("architecture.serviceProjectPaths", serviceProjectPaths)
    systemProperty("architecture.serviceProjectPaths", serviceProjectPaths)
    inputs.property("architecture.moduleDirectories", moduleDirectories)
    systemProperty("architecture.moduleDirectories", moduleDirectories)
    inputs.dir(apiDocumentDirectory)
    systemProperty("api.documentDirectory", apiDocumentDirectory.asFile.path)
    systemProperty("openapi.update", openApiUpdate.get())
}

val e2e = tasks.register<Test>("e2eTest") {
    description = "서비스 bootJar를 각각 별도 프로세스로 띄워 gateway 앞문으로 흐름을 확인"
    group = "verification"
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    include("com/commerce/e2e/**")
    maxHeapSize = "1g"
    allApps.forEach { app ->
        val bootJar = app.tasks.named<BootJar>("bootJar")
        dependsOn(bootJar)
        inputs.file(bootJar.flatMap { jar -> jar.archiveFile })
        systemProperty("e2e.jar.${checkNotNull(app.parent).name}", bootJar.get().archiveFile.get().asFile.path)
    }
    shouldRunAfter("test")
}

tasks.named("check") {
    dependsOn(e2e)
}
