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
    testImplementation(catalog.library("spring-boot-starter-kafka"))
    testImplementation(catalog.library("jackson-module-kotlin"))
    testImplementation(catalog.library("archunit"))
    testImplementation(catalog.library("spring-security-oauth2-jose"))
    testImplementation(catalog.library("json-schema-validator"))
}

val testSourceSet = sourceSets["test"]
val serviceProjectPaths = rootProject.subprojects
    .map { subproject -> subproject.path }
    .filter { path -> path.startsWith(":services:") && !path.startsWith(":services:gateway") }
    .map { path -> path.removePrefix(":services") }
    .sorted()
    .joinToString(",")
val moduleProjects = rootProject.subprojects.filter { subproject -> subproject.childProjects.isEmpty() }
moduleProjects.filter { module -> module.path != path }.forEach { module -> evaluationDependsOn(module.path) }
val moduleClassDirectories = moduleProjects.flatMap { module ->
    listOf("main", "test").map { sourceSet ->
        module.layout.buildDirectory.dir("classes/kotlin/$sourceSet").get().asFile
    }
}
val imagesFile = rootProject.layout.projectDirectory.file("tests/images.properties")
val contractsDirectory = rootProject.layout.projectDirectory.dir("docs/contracts")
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
    // 왜: 서비스 밖 모듈(gateway·tests/support)과 모든 모듈의 시험 클래스까지 ArchUnit이 읽도록 컴파일 결과를 넘김
    dependsOn(moduleProjects.flatMap { module -> listOf("${module.path}:classes", "${module.path}:testClasses") })
    inputs.files(moduleClassDirectories)
    systemProperty(
        "architecture.moduleClassDirectories",
        moduleClassDirectories.joinToString(",") { directory -> directory.path },
    )
    inputs.dir(contractsDirectory)
    systemProperty("contracts.directory", contractsDirectory.asFile.path)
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
    listOf("toss", "ses").forEach { provider ->
        val script = rootProject.layout.projectDirectory.file("scripts/fake-$provider.py")
        inputs.file(script)
        systemProperty("e2e.fake.$provider", script.asFile.path)
    }
    shouldRunAfter("test")
}

tasks.named("check") {
    dependsOn(e2e)
}
