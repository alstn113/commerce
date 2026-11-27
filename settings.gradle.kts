rootProject.name = "commerce"

val projectFlags = mutableMapOf<String, Set<String>>()

fun includeWithFlags(
    path: String,
    vararg flags: String,
) {
    include(path)
    projectFlags[path] = flags.toSet()
}

includeWithFlags(":order:core", "kotlin", "core")
includeWithFlags(":order:infra", "kotlin", "infra", "jpa", "kafka", "resilience")
includeWithFlags(":order:app", "kotlin", "app", "kafka", "resilience", "security")

includeWithFlags(":coupon:core", "kotlin", "core")
includeWithFlags(":coupon:infra", "kotlin", "infra", "jpa", "kafka", "redis")
includeWithFlags(":coupon:app", "kotlin", "app", "kafka", "redis", "security")

includeWithFlags(":notification:core", "kotlin", "core")
includeWithFlags(":notification:infra", "kotlin", "infra", "jpa", "resilience")
includeWithFlags(":notification:app", "kotlin", "app", "kafka", "resilience", "security")

includeWithFlags(":user:core", "kotlin", "core")
includeWithFlags(":user:infra", "kotlin", "infra", "jpa", "security")
includeWithFlags(":user:app", "kotlin", "app", "security", "validation")

includeWithFlags(":system-test", "kotlin", "system-test")

gradle.extra["projectFlags"] = projectFlags
