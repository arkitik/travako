package io.arkitik.travako.bench

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.sql.CallableStatement
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.Statement
import javax.sql.DataSource

private val EXECUTE = setOf("execute", "executeQuery", "executeUpdate", "executeBatch", "executeLargeUpdate")
private val UPDATES = setOf("executeUpdate", "executeLargeUpdate")
private val PREPARE = setOf("prepareStatement", "prepareCall")

private fun call(target: Any, method: Method, args: Array<out Any?>?): Any? = try {
    invoke(target, method, args.orEmpty())
} catch (e: InvocationTargetException) {
    throw e.targetException
}

// Reflection takes the arguments as a vararg, so the array has to be spread (once per call, a handful of elements).
@Suppress("SpreadOperator")
private fun invoke(target: Any, method: Method, args: Array<out Any?>): Any? = method.invoke(target, *args)

private fun statementType(target: Statement): Class<*> = when (target) {
    is CallableStatement -> CallableStatement::class.java
    is PreparedStatement -> PreparedStatement::class.java
    else -> Statement::class.java
}

private fun statementProxy(target: Statement, sql: String?, counter: StatementCounter): Any {
    val type = statementType(target)
    return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
        if (method.name in EXECUTE) counter.add(sql ?: args?.firstOrNull() as? String)
        val result = call(target, method, args)
        if (method.name in UPDATES && isZero(result)) counter.addNoRow()
        result
    }
}

private fun isZero(result: Any?): Boolean = (result as? Number)?.toLong() == 0L

private fun connectionProxy(target: Connection, counter: StatementCounter): Connection =
    Proxy.newProxyInstance(Connection::class.java.classLoader, arrayOf(Connection::class.java)) { _, method, args ->
        val result = call(target, method, args)
        if (result is Statement && (method.name in PREPARE || method.name == "createStatement")) {
            statementProxy(result, args?.firstOrNull() as? String, counter)
        } else {
            result
        }
    } as Connection

/** A data source whose connections count every executed statement in [counter]. */
public fun countingSource(inner: DataSource, counter: StatementCounter): DataSource = object : DataSource by inner {
    override fun getConnection(): Connection = connectionProxy(inner.connection, counter)

    override fun getConnection(username: String?, password: String?): Connection =
        connectionProxy(inner.getConnection(username, password), counter)
}
