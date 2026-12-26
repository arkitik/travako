package io.arkitik.travako.spring

import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.declaredMemberProperties
import kotlin.test.Test
import kotlin.test.assertEquals

/** FR-009: the hand-written metadata file lists every setting with the default the class really has. */
internal class ConfigurationMetadataTest {
    private val properties: List<Map<String, String>> = readProperties()

    // Each entry of "properties" is a flat object; a small reader keeps the test free of a JSON library.
    private fun readProperties(): List<Map<String, String>> {
        val text = javaClass.getResourceAsStream("/META-INF/spring-configuration-metadata.json")!!.reader().readText()
        return Regex("""\{[^{}]*\}""").findAll(text.substringAfter("\"properties\"")).map { entry(it.value) }.toList()
    }

    private fun entry(json: String): Map<String, String> =
        Regex("""["](name|defaultValue)["]:\s*(?:["]([^"]*)["]|([^,\s}]+))""").findAll(json)
            .associate { it.groupValues[1] to (it.groupValues[2].ifEmpty { it.groupValues[3] }) }

    private val dedicatedPool = "arkitik.travako.store.exposed.datasource."

    private fun kebab(name: String) = name.replace(Regex("([a-z0-9])([A-Z])"), "$1-$2").lowercase()

    private fun nestedSettings(member: KProperty1<out Any, *>): KClass<*>? =
        (member.returnType.classifier as? KClass<*>)?.takeIf { it.java.enclosingClass == TravakoProperties::class.java }

    private fun leaves(type: KClass<*>, prefix: String): List<String> =
        type.declaredMemberProperties.flatMap { member ->
            val nested = nestedSettings(member)
            val name = prefix + kebab(member.name)
            if (nested != null) leaves(nested, "$name.") else listOf(name)
        }

    @Test
    fun `the metadata lists exactly the settings of the properties class`() {
        val listed = properties.map { it.getValue("name") }.filterNot { it.startsWith(dedicatedPool) }.sorted()
        assertEquals(leaves(TravakoProperties::class, "arkitik.travako.").sorted(), listed)
    }

    @Test
    fun `binding the defaults of the metadata gives the defaults of the class`() {
        val defaults = properties.filter { "defaultValue" in it }
            .associate { it.getValue("name") to it.getValue("defaultValue") }
        val source = MapConfigurationPropertySource(defaults + ("arkitik.travako.cluster" to "c"))
        val bound = Binder(source).bind("arkitik.travako", TravakoProperties::class.java).get()
        assertEquals(TravakoProperties(cluster = "c"), bound)
    }
}
