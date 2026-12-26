package io.arkitik.travako.engine

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import kotlin.test.Test

internal class PackageRulesTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.engine")

    @Test
    fun `code does not depend on frameworks`() {
        noClasses()
            .should().dependOnClassesThat().resideInAnyPackage(
                "org.springframework..",
                "org.jetbrains.exposed..",
                "io.arkitik.radix..",
                "java.sql..",
                "io.arkitik.travako.store.exposed..",
            )
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `packages are free of cycles`() {
        slices().matching("io.arkitik.travako.engine.(*)..")
            .should().beFreeOfCycles()
            .allowEmptyShould(true)
            .check(classes)
    }

    @Test
    fun `loop does not depend on run`() {
        noClasses()
            .that().resideInAPackage("io.arkitik.travako.engine.loop..")
            .should().dependOnClassesThat().resideInAPackage("io.arkitik.travako.engine.run..")
            .allowEmptyShould(true)
            .check(classes)
    }
}
