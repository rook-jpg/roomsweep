package com.rookjpg.roomsweep.net

import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class LanFinding(
    val host: String,
    val openPorts: List<Int>,
    val likelyCamera: Boolean
) {
    fun describe(): String {
        val ports = openPorts.joinToString(", ") { "$it" }
        val label = if (likelyCamera) "camera-like ports" else "open ports"
        return "$host  $label: $ports"
    }
}

/**
 * Finds hosts on the network you are already connected to and looks for the
 * ports cameras and recorders listen on.
 *
 * What this can and cannot do, stated plainly:
 *
 * - It only sees devices that answer on the same subnet as your phone.
 * - It cannot read MAC addresses on a modern Android without root, so it cannot
 *   name the vendor. Ports are the only signal it has.
 * - An open RTSP port (554 or 8554) or a recorder port (37777, 34567, 8000) is a
 *   strong hint that a camera is on that address. It is not proof, and a closed
 *   port proves nothing either: plenty of cameras sit behind a password or
 *   ignore strangers entirely.
 * - A camera that is not on the network, which is the usual case for a hidden
 *   one, is invisible to this scan. That is why the lens scan is the main tool.
 */
object LanScanner {

    private val CAMERA_PORTS = listOf(554, 8554, 37777, 34567, 8000, 80, 443, 8080)

    private val STRONG_HINTS = setOf(554, 8554, 37777, 34567, 8000)

    private const val CONNECT_TIMEOUT_MS = 250
    private const val THREADS = 32

    /** Pure helper, kept separate so it can be unit tested. */
    fun subnetPrefix(ip: String): String? {
        val parts = ip.split(".")
        if (parts.size != 4) return null
        for (part in parts) {
            val value = part.toIntOrNull() ?: return null
            if (value !in 0..255) return null
        }
        return parts.take(3).joinToString(".")
    }

    fun localIpv4(): String? {
        val interfaces = try {
            NetworkInterface.getNetworkInterfaces()
        } catch (t: Throwable) {
            return null
        } ?: return null

        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback) continue
            val addresses = try {
                iface.inetAddresses
            } catch (t: Throwable) {
                continue
            }
            for (address in addresses) {
                val host = address.hostAddress ?: continue
                if (address.isLoopbackAddress) continue
                if (host.contains(':')) continue
                if (address.isSiteLocalAddress) return host
            }
        }
        return null
    }

    fun scan(onProgress: (checked: Int, total: Int) -> Unit): List<LanFinding> {
        val localIp = localIpv4() ?: return emptyList()
        val prefix = subnetPrefix(localIp) ?: return emptyList()

        val pool = Executors.newFixedThreadPool(THREADS)
        try {
            val tasks = (1..254).map { last ->
                Callable {
                    val host = "$prefix.$last"
                    if (host == localIp) return@Callable null
                    val open = CAMERA_PORTS.filter { port -> isOpen(host, port) }
                    if (open.isEmpty()) {
                        null
                    } else {
                        LanFinding(
                            host = host,
                            openPorts = open,
                            likelyCamera = open.any { STRONG_HINTS.contains(it) }
                        )
                    }
                }
            }

            val futures = pool.invokeAll(tasks, 120, TimeUnit.SECONDS)
            val findings = ArrayList<LanFinding>()
            var checked = 0
            for (future in futures) {
                checked++
                onProgress(checked, futures.size)
                try {
                    val value = future.get()
                    if (value != null) findings.add(value)
                } catch (t: Throwable) {
                    // One unreachable host must not stop the sweep.
                }
            }
            return findings.sortedBy { it.host }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun isOpen(host: String, port: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                true
            }
        } catch (t: Throwable) {
            false
        }
    }
}
