package io.arkitik.travako.store.exposed

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

internal class PackageRulesTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.store.exposed")

    @Test
    fun `the store depends on neither the engine nor a framework`() {
        noClasses()
            .should().dependOnClassesThat().resideInAnyPackage(
                "io.arkitik.travako.engine..",
                "org.springframework..",
                "io.arkitik.radix..",
            )
            .allowEmptyShould(true)
            .check(classes)
    }
}
