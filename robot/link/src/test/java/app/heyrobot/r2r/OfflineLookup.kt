package app.heyrobot.r2r

import java.net.InetAddress
import java.net.UnknownHostException

/** A lookup for unit tests that never touches the network: literals parse, "localhost" is loopback, any other name is unknown. */
internal fun offlineLookup(host: String): List<InetAddress> = when {
    host == "localhost" -> listOf(InetAddress.getLoopbackAddress())
    host.isNotEmpty() && (host.first().isDigit() || host.contains(':')) -> listOf(InetAddress.getByName(host))
    else -> throw UnknownHostException(host)
}
