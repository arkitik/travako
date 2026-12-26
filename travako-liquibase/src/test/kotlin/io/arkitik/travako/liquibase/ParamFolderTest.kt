package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** data-model.md `V4Job.params`: flat JSON of strings, all values kept, nothing cut. */
internal class ParamFolderTest {
    @Test
    fun `no params give an empty object`() {
        assertEquals("{}", ParamFolder.fold(emptyMap()))
    }

    @Test
    fun `keys are sorted and empty and NULL values are kept as empty strings`() {
        assertEquals("""{"a":"","b":"","c":"x"}""", ParamFolder.fold(mapOf("c" to "x", "b" to null, "a" to "")))
    }

    // A raw string cannot hold the control characters this test needs, so the escapes stay.
    @Suppress("StringShouldBeRawString")
    @Test
    fun `quotes, backslashes and control characters are escaped and other text is kept`() {
        assertEquals("""{"k":"a\"b\\c\u000ad\u0009é"}""", ParamFolder.fold(mapOf("k" to "a\"b\\c\nd\té")))
    }

    @Test
    fun `params over 65535 bytes of UTF-8 are skipped, not cut, and a value at the limit is kept`() {
        val atLimit = "x".repeat(65_535 - """{"k":""}""".length)
        assertEquals(65_535, ParamFolder.fold(mapOf("k" to atLimit)).toByteArray().size)
        val skip = assertFailsWith<SkipJob> { ParamFolder.fold(mapOf("k" to atLimit + "x")) }
        assertEquals(SkipReason.PARAMS_TOO_LARGE, skip.reason)
        assertFailsWith<SkipJob> { ParamFolder.fold(mapOf("k" to "é".repeat(32_768))) }
    }
}
