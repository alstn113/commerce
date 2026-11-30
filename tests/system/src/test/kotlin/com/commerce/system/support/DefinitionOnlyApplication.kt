package com.commerce.system.support

import org.springframework.boot.ApplicationContextFactory
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.annotation.AnnotatedElementUtils
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.util.ClassUtils
import org.springframework.web.bind.annotation.RestController

fun runDefinitionsOnly(
    application: Class<*>,
    configName: String,
    vararg arguments: String,
): ConfigurableApplicationContext {
    return SpringApplicationBuilder(application)
        .properties("spring.config.name=$configName")
        .profiles("test")
        .contextFactory(ApplicationContextFactory { DefinitionOnlyContext() })
        .run("--server.port=0", *arguments)
}

fun ConfigurableApplicationContext.controllerTypes(): List<Class<*>> {
    // 왜: springdoc의 문서 컨트롤러는 문서를 켠 프로필(local·시험)에서 역할과 상관없이 뜨고 우리 컨트롤러가 아님
    return beanTypes().filter { type ->
        AnnotatedElementUtils.hasAnnotation(type, RestController::class.java) &&
            !type.name.startsWith(SPRINGDOC_PACKAGE)
    }
}

fun ConfigurableApplicationContext.backgroundTypes(): List<Class<*>> {
    return beanTypes().filter { type ->
        AnnotatedElementUtils.hasAnnotation(type, EnableScheduling::class.java) ||
            type.declaredMethods.any { method ->
                AnnotatedElementUtils.hasAnnotation(method, Scheduled::class.java) ||
                    AnnotatedElementUtils.hasAnnotation(method, KafkaListener::class.java)
            }
    }
}

fun Throwable.causes(): Sequence<Throwable> {
    return generateSequence(this) { throwable -> throwable.cause }
}

private fun ConfigurableApplicationContext.beanTypes(): List<Class<*>> {
    return beanFactory.beanDefinitionNames.mapNotNull { beanName ->
        beanFactory.getType(beanName, false)?.let { type -> ClassUtils.getUserClass(type) }
    }
}

private const val SPRINGDOC_PACKAGE = "org.springdoc."
