package io.arkitik.travako.spring

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import kotlin.test.Test
import kotlin.test.assertEquals

/** SC-004 and FR-006, FR-011: the starter is wiring only and defines no annotation. */
class PackageRulesTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.spring")

    @Test
    fun `the starter defines no annotation`() {
        assertEquals(emptyList(), classes.filter { it.isAnnotation }.map { it.name })
    }

    @Test
    fun `the starter reaches the engine only through its builder and settings, never its loops, runs or schedules`() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage(
            "io.arkitik.travako.engine.run..",
            "io.arkitik.travako.engine.loop..",
            "io.arkitik.travako.engine.schedule..",
            "io.arkitik.travako.engine.event..",
        ).allowEmptyShould(true).check(classes)
    }

    @Test
    fun `the starter uses the store package only through the store, its config and the two settings enums`() {
        val allowed = nameMatching(
            """io\.arkitik\.travako\.store\.exposed\.(ExposedStore|ExposedStoreConfig|SchemaMode|ClaimStrategy)""",
        )
        val otherStoreClasses = resideInAPackage("io.arkitik.travako.store.exposed..").and(not(allowed))
        noClasses().should().dependOnClassesThat(otherStoreClasses).allowEmptyShould(true).check(classes)
    }

    @Test
    fun `the starter has no database code of its own`() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage("org.jetbrains.exposed..", "java.sql..")
            .allowEmptyShould(true).check(classes)
    }
}
