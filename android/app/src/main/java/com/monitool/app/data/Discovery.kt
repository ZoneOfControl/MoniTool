package com.monitool.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

const val DISCOVERY_PORT = 47801
const val AGENT_PORT = 47800
private const val PROBE = "MONITOOL_DISCOVER_V1"

/** Broadcasts a probe on every IPv4 interface and collects agents that answer within [timeoutMs]. */
suspend fun discoverPcs(timeoutMs: Int = 1500): List<FoundPc> = withContext(Dispatchers.IO) {
    val found = linkedMapOf<String, FoundPc>()
    DatagramSocket().use { sock ->
        sock.broadcast = true
        sock.soTimeout = 250
        val payload = PROBE.toByteArray()
        val targets = buildSet {
            add(InetAddress.getByName("255.255.255.255"))
            runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.interfaceAddresses }
                    .mapNotNull { it.broadcast }
                    .forEach { add(it) }
            }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        var nextSend = 0L
        val buf = ByteArray(2048)
        while (System.currentTimeMillis() < deadline) {
            if (System.currentTimeMillis() >= nextSend) {
                targets.forEach { runCatching { sock.send(DatagramPacket(payload, payload.size, it, DISCOVERY_PORT)) } }
                nextSend = System.currentTimeMillis() + 500
            }
            try {
                val p = DatagramPacket(buf, buf.size)
                sock.receive(p)
                val o = JSONObject(String(p.data, 0, p.length))
                if (o.optString("app") == "monitool") {
                    val id = o.getString("id")
                    found[id] = FoundPc(id, o.optString("name", "PC"), p.address.hostAddress ?: continue,
                        o.optInt("port", AGENT_PORT), o.optString("ver"))
                }
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
            }
        }
    }
    found.values.toList()
}
