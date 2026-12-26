package io.arkitik.travako.store.memory

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test

internal class PackageRulesTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.store.memory")

    @Test
    fun `the memory store depends on neither the engine, Exposed nor a framework`() {
        noClasses()
            .should().dependOnClassesThat().resideInAnyPackage(
                "io.arkitik.travako.engine..",
                "io.arkitik.travako.store.exposed..",
                "org.jetbrains.exposed..",
                "org.springframework..",
                "io.arkitik.radix..",
            )
            .allowEmptyShould(true)
            .check(classes)
    }
}
