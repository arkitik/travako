package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.sql.Connection
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

private const val LOCK_NOT_AVAILABLE = "55P03"
private const val MYSQL_GOT_IT = 1
private const val MILLIS_PER_SECOND = 1000L
private val H2_LOCKS = ConcurrentHashMap<String, ReentrantLock>()

/**
 * A 64-bit key from a name: the first eight bytes of its SHA-256, which is stable across JVMs and makes a collision
 * with another schema's name or an application's own advisory lock practically impossible (PostgreSQL `bigint` key).
 */
internal fun wideLockKey(name: String): Long =
    ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(name.toByteArray(Charsets.UTF_8))).long

internal fun wholeSeconds(timeout: Duration): Long =
    maxOf(1L, (timeout.toMillis() + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND)

/**
 * Takes a transaction-level advisory lock; it is released when this transaction ends, so the creation that follows in
 * the same transaction is covered until its commit. `lock_timeout` bounds the wait and is lifted afterwards.
 */
internal fun JdbcTransaction.lockPostgres(name: String, timeout: Duration) {
    exec("SET LOCAL lock_timeout = '${timeout.toMillis()}ms'")
    try {
        exec("SELECT pg_advisory_xact_lock(${wideLockKey(name)})") { it.next() }
    } catch (e: ExposedSQLException) {
        throw if (e.sqlState == LOCK_NOT_AVAILABLE) lockTimedOut(timeout, e) else e
    }
    exec("SET LOCAL lock_timeout = 0")
}

/** `GET_LOCK` lives as long as the connection, so it is released explicitly, on the same connection. */
internal fun JdbcTransaction.lockMysql(name: String, timeout: Duration): () -> Unit {
    val answer = exec("SELECT GET_LOCK('$name', ${wholeSeconds(timeout)})") { rs ->
        if (rs.next()) rs.getInt(1).takeUnless { rs.wasNull() } else null
    }
    if (answer != MYSQL_GOT_IT) throw lockTimedOut(timeout)
    return { exec("SELECT RELEASE_LOCK('$name')") { it.next() } }
}

/** H2 has no named lock, so nodes of one JVM (the in-memory case) wait for each other on a lock per database URL. */
internal fun JdbcTransaction.lockH2(name: String, timeout: Duration): () -> Unit {
    val url = (connection.connection as Connection).metaData.url
    val lock = H2_LOCKS.computeIfAbsent("$url|$name") { ReentrantLock() }
    if (!lock.tryLock(timeout.toMillis(), TimeUnit.MILLISECONDS)) throw lockTimedOut(timeout)
    return { lock.unlock() }
}
