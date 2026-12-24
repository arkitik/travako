package io.arkitik.travako.store.exposed

import io.arkitik.travako.InvalidJobSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ParamsJsonTest {
    private fun roundTrip(params: Map<String, String>) = ParamsJson.decode(ParamsJson.encode(params))

    @Test
    fun `an empty map is an empty object`() {
        assertEquals("{}", ParamsJson.encode(emptyMap()))
        assertEquals(emptyMap(), ParamsJson.decode("{}"))
    }

    @Test
    fun `values come back unchanged`() {
        val params = mapOf(
            "a" to "1",
            "b" to "",
            "c" to String(charArrayOf('"', '\\', '/', '\t', '\n', ' ')),
            "ключ" to "значение \u0001",
        )
        assertEquals(params, roundTrip(params))
    }

    @Test
    fun `whitespace and unicode escapes in stored text are read`() {
        assertEquals(mapOf("k" to "A\u00e9"), ParamsJson.decode(""" { "k" : "\u0041\u00e9" } """))
    }

    @Test
    fun `damaged text is refused`() {
        listOf("", "[]", """{"a":1}""", """{"a":"b"""", """{"a" "b"}""", """{"a":"\x"}""", "{} x").forEach {
            assertFailsWith<IllegalArgumentException>(it) { ParamsJson.decode(it) }
        }
    }

    @Test
    fun `params longer than the limit are rejected on write`() {
        val big = mapOf("k" to "x".repeat(ParamsJson.MAX_CHARS))
        assertFailsWith<InvalidJobSpec> { ParamsJson.encode(big) }
    }
}
