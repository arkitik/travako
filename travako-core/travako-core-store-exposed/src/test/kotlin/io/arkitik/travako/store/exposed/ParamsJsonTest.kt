package io.arkitik.travako.store.exposed

import io.arkitik.travako.InvalidJobSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class ParamsJsonTest {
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
        val big = mapOf("k" to "x".repeat(ParamsJson.MAX_BYTES))
        assertFailsWith<InvalidJobSpec> { ParamsJson.encode(big) }
    }

    @Test
    fun `the limit counts UTF-8 bytes, not characters`() {
        val arabic = "\u0639".repeat(ParamsJson.MAX_BYTES / 2)
        assertFailsWith<InvalidJobSpec> { ParamsJson.encode(mapOf("k" to arabic)) }
        val emoji = "\uD83D\uDE00".repeat(ParamsJson.MAX_BYTES / 4)
        assertFailsWith<InvalidJobSpec> { ParamsJson.encode(mapOf("k" to emoji)) }
        val fits = "\u0639".repeat(ParamsJson.MAX_BYTES / 2 - 10)
        assertEquals(mapOf("k" to fits), ParamsJson.decode(ParamsJson.encode(mapOf("k" to fits))))
    }
}
