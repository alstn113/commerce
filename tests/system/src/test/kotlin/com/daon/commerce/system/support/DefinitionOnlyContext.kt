package com.daon.commerce.system.support

import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext

class DefinitionOnlyContext : AnnotationConfigServletWebServerApplicationContext() {
    override fun finishBeanFactoryInitialization(beanFactory: ConfigurableListableBeanFactory) {
        beanFactory.freezeConfiguration()
    }
}
