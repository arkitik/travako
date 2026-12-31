package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.core.VarCharColumnType
import org.jetbrains.exposed.v1.core.vendors.DatabaseDialect
import org.jetbrains.exposed.v1.core.vendors.MariaDBDialect
import org.jetbrains.exposed.v1.core.vendors.MysqlDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect

/**
 * A text column that names something (job key, handler, cluster, runner). Case, accents and trailing spaces must
 * count, and MySQL and MariaDB ignore them with their default collations, so the column names a binary one there.
 */
internal class NameColumnType(length: Int) : VarCharColumnType(length) {
    override fun sqlType(): String = super.sqlType() + nameCollation(currentDialect)
}

// MariaDB first: its dialect extends the MySQL one. Its `utf8mb4_bin` ignores trailing spaces; `nopad` does not.
internal fun nameCollation(dialect: DatabaseDialect): String = when (dialect) {
    is MariaDBDialect -> " CHARACTER SET utf8mb4 COLLATE utf8mb4_nopad_bin"
    is MysqlDialect -> " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin"
    else -> ""
}
