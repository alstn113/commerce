package com.daon.commerce.system.support

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.library.dependencies.SliceAssignment
import com.tngtech.archunit.library.dependencies.SliceIdentifier

internal object CoreDomainSlices : SliceAssignment {
    private val corePackagePattern =
        Regex("^com\\.daon\\.commerce\\.([a-z]+)\\.([a-z]+)\\.(domain|application)(\\..*)?$")

    override fun getIdentifierOf(javaClass: JavaClass): SliceIdentifier {
        val match = corePackagePattern.find(javaClass.packageName) ?: return SliceIdentifier.ignore()
        val service = match.groupValues[1]
        val domain = match.groupValues[2]
        return SliceIdentifier.of("$service.$domain")
    }

    override fun getDescription(): String {
        return "서비스·도메인별 domain·application 묶음"
    }
}
