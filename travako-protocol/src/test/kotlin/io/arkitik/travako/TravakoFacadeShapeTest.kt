package io.arkitik.travako

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pins the public surface of [Travako] listed in contracts/protocol-api.md. */
internal class TravakoFacadeShapeTest {
    @Test
    fun `facade declares the contract methods and is closeable`() {
        val names = Travako::class.java.declaredMethods.map { it.name }.toSet()
        val expected = setOf(
            "schedule", "scheduleIfAbsent", "reschedule", "updateParams", "pause", "resume", "triggerNow",
            "cancel", "get", "list", "registerHandler", "unregisterHandler", "handlers", "start",
        )
        assertTrue(names.containsAll(expected), "missing: ${expected - names}")
        assertTrue(AutoCloseable::class.java.isAssignableFrom(Travako::class.java))
    }

    @Test
    fun `register handler has a name form and a class form`() {
        val forms = Travako::class.java.declaredMethods.filter { it.name == "registerHandler" }
        assertEquals(2, forms.size)
    }
}
