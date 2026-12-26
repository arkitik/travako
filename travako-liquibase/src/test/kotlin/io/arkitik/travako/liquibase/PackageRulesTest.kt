package io.arkitik.travako.liquibase

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test
import kotlin.test.assertEquals

/** FR-012 and research R7: the migration depends on no engine, store or framework; Liquibase can build its classes. */
internal class PackageRulesTest {
    private val main = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.liquibase")

    @Test
    fun `no class of the migration depends on the engine, the store, Exposed or Spring`() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage(
            "io.arkitik.travako.engine..",
            "io.arkitik.travako.store..",
            "org.jetbrains.exposed..",
            "org.springframework..",
        ).check(main)
    }

    @Test
    fun `the three classes that Liquibase loads by name have a public constructor without parameters`() {
        listOf(MigrateV3Jobs::class.java, ZoneAndLayoutCheck::class.java, DropGuard::class.java).forEach {
            assertEquals(0, it.getConstructor().parameterCount, it.name)
        }
    }
}
