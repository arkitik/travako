package io.arkitik.travako.liquibase

import liquibase.database.Database
import liquibase.exception.CustomPreconditionFailedException
import liquibase.precondition.CustomPrecondition
import java.sql.SQLException

/**
 * Liquibase precondition of the opt-in clean-up (`travako.drop-v3=true`): stops the run, before any table is dropped,
 * when a table that is not a Travako v3 table has a foreign key to one that would be dropped, because that drop would
 * fail part-way. It is a change set that always runs (it must run at the moment of the drop, not once with the
 * migration). Does nothing when the parameter is not `true`. Public only
 * because Liquibase loads it by class name.
 */
public class DropGuard : CustomPrecondition {
    private var prefixText: String? = null
    private var dropText: String? = null

    public fun setTablePrefix(value: String?) {
        prefixText = value
    }

    public fun setDropV3(value: String?) {
        dropText = value
    }

    /** Oracle reports a referencing table as `OWNER.TABLE`; only the schema of the run is stripped, so a table of
     * the same name in another schema is not mistaken for a v3 table. */
    private fun unqualified(table: String, database: Database): String =
        table.removePrefix("${database.defaultSchemaName}.")

    // The drop change sets compare the parameter with `true` exactly (Liquibase does not ignore case), so another
    // way of writing it would drop nothing and say nothing: it stops the run instead.
    private fun isRequested(): Boolean {
        val text = dropText.orEmpty()
        if (text.trim().equals("true", ignoreCase = true) && text != "true") {
            throw CustomPreconditionFailedException(
                "travako.drop-v3 is '$text' but must be exactly 'true' (lower case, no spaces) to drop the v3 " +
                    "tables; nothing was dropped",
            )
        }
        return text == "true"
    }

    override fun check(database: Database) {
        if (!isRequested()) return
        val tables = TableNames(prefixText.orEmpty().trim())
        val own = tables.v3All.map { it.lowercase() }.toSet()
        val foreign = try {
            ForeignKeys(database).pointingAt(tables.v3All).filter { unqualified(it.from, database).lowercase() !in own }
        } catch (e: SQLException) {
            val reason = "the foreign keys of the v3 tables could not be read: ${e.message}"
            throw CustomPreconditionFailedException(reason, e)
        }
        if (foreign.isNotEmpty()) {
            val names = foreign.joinToString { "${it.from} (to ${it.to})" }
            throw CustomPreconditionFailedException(
                "travako.drop-v3 would fail part-way: $names reference a v3 table, so nothing was dropped and no " +
                    "foreign key was removed; remove those foreign keys or drop the v3 tables by hand",
            )
        }
    }
}
