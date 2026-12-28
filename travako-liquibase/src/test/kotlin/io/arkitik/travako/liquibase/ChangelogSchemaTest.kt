package io.arkitik.travako.liquibase

import org.xml.sax.SAXException
import java.io.File
import javax.xml.XMLConstants
import javax.xml.transform.stream.StreamSource
import javax.xml.validation.SchemaFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Every changelog is valid against the Liquibase XSD of the version in use, element by element: a changelog that the
 * parser rejects (an unknown attribute, a wrong element) fails every run of it, which no test on a database would
 * show before it is the only thing that fails.
 */
internal class ChangelogSchemaTest {
    private val schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
        .newSchema(javaClass.classLoader.getResource("www.liquibase.org/xml/ns/dbchangelog/dbchangelog-latest.xsd"))

    private fun changelogs(): List<File> {
        val root = File(javaClass.classLoader.getResource("db/changelog/travako")!!.toURI())
        return root.walkTopDown().filter { it.isFile && it.extension == "xml" }.toList()
    }

    @Test
    fun `every changelog of the module is valid against the Liquibase schema`() {
        val files = changelogs()
        assertTrue(files.size >= 5, "the changelogs were not found: $files")
        val invalid = files.mapNotNull { file ->
            try {
                schema.newValidator().validate(StreamSource(file))
                null
            } catch (e: SAXException) {
                "${file.name}: ${e.message}"
            }
        }
        assertTrue(invalid.isEmpty(), invalid.joinToString("\n"))
    }
}
