package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.jdbc.Database
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

internal class TransactionsTest {
    private val db = TestDatabase()
    private val tx = Transactions(Database.connect(db.dataSource))

    @Test
    fun `a database failure becomes a store failure`() {
        assertFailsWith<StoreFailure> { tx.run { exec("SELECT * FROM missing_table") } }
    }

    @Test
    fun `a constraint violation can be turned into null, other failures still fail`() {
        db.sql("CREATE TABLE t (id INT PRIMARY KEY)")
        db.sql("INSERT INTO t VALUES (1)")
        assertNull(tx.orNullOnConflict { exec("INSERT INTO t VALUES (1)"); "x" })
        assertEquals("ok", tx.orNullOnConflict { exec("INSERT INTO t VALUES (2)"); "ok" })
        assertFailsWith<StoreFailure> { tx.orNullOnConflict { exec("SELECT * FROM missing_table"); "x" } }
    }
}
