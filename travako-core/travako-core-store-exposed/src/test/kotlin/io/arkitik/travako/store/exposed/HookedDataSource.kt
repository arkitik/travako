package io.arkitik.travako.store.exposed

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource

/**
 * A `DataSource` that can run an action, or break the connection, just before one chosen statement is prepared. This
 * puts another node's write exactly between two statements of a store call (a race that is hard to hit by chance).
 */
internal class HookedDataSource(private val delegate: DataSource) : DataSource by delegate {
    private class Hook(val matches: (String) -> Boolean, var times: Int, val action: (Connection) -> Unit)

    @Volatile
    private var hook: Hook? = null

    /** Runs [action] once, before the next statement for which [matches] holds. */
    fun before(matches: (String) -> Boolean, action: () -> Unit) {
        hook = Hook(matches, 1) { action() }
    }

    /**
     * Closes the connection and fails, at the next [times] statements for which [matches] holds. Exposed retries a
     * failed transaction itself, so a test that wants the failure to surface must fail more often than it retries.
     */
    fun dropConnectionAt(times: Int = RETRIES_AND_ONE, matches: (String) -> Boolean) {
        hook = Hook(matches, times) { connection ->
            connection.close()
            throw SQLException("connection dropped by the test", "08006")
        }
    }

    /**
     * Fails every statement for which [matches] holds, with the given SQL state and vendor code, until the test ends;
     * a test counts the statements it is asked about, so a repeat of a failed call shows as a second one.
     */
    fun failEvery(sqlState: String, errorCode: Int, matches: (String) -> Boolean) {
        hook = Hook(matches, Int.MAX_VALUE) {
            throw SQLException("failure of the test", sqlState, errorCode)
        }
    }

    @Volatile
    private var onConnect: ((Connection) -> Unit)? = null

    /** Runs [action] on every connection that is handed out, for example to set the session zone. */
    fun onConnection(action: (Connection) -> Unit) {
        onConnect = action
    }

    /** Fails the next [times] requests for a connection, after [skip] have succeeded. */
    fun failConnections(skip: Int, times: Int) {
        connectionsToSkip = skip
        connectionsToFail = times
    }

    @Volatile
    private var commitTrigger: ((String) -> Boolean)? = null

    /**
     * The commit of the transaction that runs the next statement for which [matches] holds really commits and then
     * fails once, as a lost reply to a commit does: the change is stored and the caller is told it failed.
     */
    fun loseCommitReplyAfter(matches: (String) -> Boolean) {
        commitTrigger = matches
    }

    @Volatile
    private var connectionsToSkip = 0
    @Volatile
    private var connectionsToFail = 0

    override fun getConnection(): Connection {
        if (connectionsToSkip > 0) {
            connectionsToSkip--
        } else if (connectionsToFail > 0) {
            connectionsToFail--
            throw SQLException("no connection for the test", "08001")
        }
        return wrap(delegate.connection.also { onConnect?.invoke(it) })
    }

    private fun wrap(connection: Connection): Connection {
        var commitFails = false
        val loader = Connection::class.java.classLoader
        return Proxy.newProxyInstance(loader, arrayOf(Connection::class.java)) { _, method, args ->
            val sql = args?.firstOrNull() as? String
            if (method.name == "prepareStatement" && sql != null) {
                fire(sql, connection)
                if (commitTrigger?.invoke(sql) == true) {
                    commitTrigger = null
                    commitFails = true
                }
            }
            val result = invoke(connection, method, args)
            if (method.name == "commit" && commitFails) {
                commitFails = false
                throw SQLException("the reply to the commit was lost (test)", "08006")
            }
            result
        } as Connection
    }

    private fun invoke(connection: Connection, method: java.lang.reflect.Method, args: Array<Any?>?): Any? = try {
        method.invoke(connection, *args.orEmpty())
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }

    private fun fire(sql: String, connection: Connection) {
        val current = hook ?: return
        if (current.matches(sql)) {
            if (--current.times <= 0) hook = null
            current.action(connection)
        }
    }
}

private const val RETRIES_AND_ONE = 10

/** A claim statement: the update that makes a job RUNNING. */
internal fun isClaimUpdate(sql: String) =
    sql.lowercase().let { it.startsWith("update") && "lease_until" in it && "owner" in it }

/** The update that stores an outcome of a run. */
internal fun isCompleteUpdate(sql: String) = sql.lowercase().let { it.startsWith("update") && "last_error" in it }
