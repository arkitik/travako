package io.arkitik.travako.engine

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.UUID

internal object HostName {
    fun local(): String = InetAddress.getLocalHost().hostName

    /**
     * The host a runner registers with, by [lookup]. A node may take over its own id from the same host, so a machine
     * whose name cannot be resolved gets a unique one: two of them must not pass for one host.
     */
    fun ofRunner(lookup: () -> String): String = orElse("unknown-" + UUID.randomUUID(), lookup)

    fun orElse(fallback: String, lookup: () -> String = ::local): String = try {
        lookup()
    } catch (_: UnknownHostException) {
        fallback
    }
}
