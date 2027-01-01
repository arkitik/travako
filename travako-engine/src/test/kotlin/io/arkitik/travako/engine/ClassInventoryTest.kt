package io.arkitik.travako.engine

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Catches drift between the code and plan.md "Source Code": the source files of every package, and the public
 * types. A new file or a new public class must be added here and to plan.md (or the plan fixed) in the same change.
 */
internal class ClassInventoryTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("io.arkitik.travako.engine")
        .filter { it.enclosingClass.isEmpty }

    private fun filesOf(pkg: String): Set<String> =
        classes.filter { it.packageName == pkg }.map { it.source.get().fileName.get() }.toSet()

    private fun String.files(): Set<String> = trim().split(Regex("\\s+")).toSet()

    // The files of plan.md Source Code, per package. JavaSmokeTest (src/test/java, Phase 11) is in the plan but is a
    // test source, which this main-source inventory does not scan, so it cannot fail here before it exists.
    private val planned = mapOf(
        "io.arkitik.travako.engine" to
            ("TravakoEngine.kt EngineBuilder.kt EngineConfig.kt EngineSettings.kt EngineWiring.kt TravakoRuntime.kt " +
                "TravakoFacade.kt JobAdmin.kt DeclaredJobSync.kt HostName.kt").files(),
        "io.arkitik.travako.engine.loop" to
            ("Loop.kt LoopScheduler.kt TaskScheduler.kt PollLoop.kt HeartbeatLoop.kt HousekeepingLoop.kt " +
                "PollWakeup.kt RunningWork.kt LeaseWatch.kt LeaseSweep.kt").files(),
        "io.arkitik.travako.engine.run" to
            ("WorkerPool.kt JobRunner.kt RunExecutor.kt MisfireCheck.kt OutcomeFactory.kt Backoff.kt " +
                "TimeoutWatch.kt RunningJobs.kt RunContext.kt Completions.kt RunClock.kt").files(),
        "io.arkitik.travako.engine.event" to "ListenerDispatcher.kt".files(),
        "io.arkitik.travako.engine.handler" to
            "HandlerRegistry.kt JobResolver.kt JobFactory.kt ClassHandlers.kt MissingHandlerCache.kt".files(),
        "io.arkitik.travako.engine.schedule" to
            ("NextFireCalculator.kt CronNextFire.kt FixedRateNextFire.kt FixedDelayNextFire.kt OnceNextFire.kt " +
                "CronParser.kt CronField.kt CronExpression.kt FirstFire.kt LongestWait.kt").files(),
    )

    @Test
    fun `every package has exactly the files of plan md`() {
        val actual = classes.map { it.packageName }.toSet().associateWith { filesOf(it) }
        assertEquals(planned.toSortedMap(), actual.toSortedMap())
    }

    // Kotlin `internal` is public on the JVM, so the public classes are read from the sources: a type that is not
    // marked `internal` or `private`, and is not nested in a declaration that is.
    private fun publicTypes(): Set<String> = Files.walk(Path.of("src/main/kotlin")).use { paths ->
        paths.filter { it.toString().endsWith(".kt") }.toList()
            .flatMap { publicTypesIn(Files.readAllLines(it)) }.toSet()
    }

    private fun publicTypesIn(lines: List<String>): List<String> {
        val declaration = Regex("""^\s*(?:(?:fun|data|enum|sealed) )?(?:class|object|interface) (\w+)""")
        var hidden = false
        return lines.mapNotNull { line ->
            val name = declaration.find(line)?.groupValues?.get(1)
            if (line.startsWith("internal ") || line.startsWith("private ")) hidden = true
            else if (name != null && !line.first().isWhitespace()) hidden = false
            name.takeUnless { hidden }
        }
    }

    @Test
    fun `the public types are exactly the engine API`() {
        val expected = setOf(
            "TravakoEngine", "EngineBuilder", "EngineConfig", "Builder", "SyncMode", "ClassHandlers", "JobFactory",
        )
        assertEquals(expected.sorted(), publicTypes().sorted())
    }
}
