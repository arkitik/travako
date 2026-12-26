package io.arkitik.travako.store

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import kotlin.test.Test

internal class PackageRulesTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.store")

    @Test
    fun `code does not depend on frameworks`() {
        noClasses()
            .should().dependOnClassesThat().resideInAnyPackage(
                "org.springframework..",
                "org.jetbrains.exposed..",
                "io.arkitik.radix..",
            )
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `packages are free of cycles`() {
        slices().matching("io.arkitik.travako.store.(*)..")
            .should().beFreeOfCycles()
            .allowEmptyShould(true)
            .check(classes)
    }
}
