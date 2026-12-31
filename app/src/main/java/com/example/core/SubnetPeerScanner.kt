package com.example.core

import com.example.data.NearbyPeer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Single-socket active TCP /api/ping scanner for local Wi-Fi subnets.
 * Tuned for real Wi-Fi 6 / dual-band home routers and Android Doze/power-save wake latency.
 */
object SubnetPeerScanner {

    private const val PRIMARY_PORT = 8765
    private val SECONDARY_PORTS = listOf(8766, 8767, 8768)
    private const val CONNECT_TIMEOUT_MS = 700
    private const val READ_TIMEOUT_MS = 1200
    private const val MAX_CONCURRENCY = 24

    data class ScanSummary(
        val foundCount: Int,
        val blockedByPermission: Boolean
    )

    suspend fun scanSubnet(
        localIp: String,
        localDeviceId: String,
        onProgress: (percent: Int) -> Unit = {},
        onPeerFound: (NearbyPeer) -> Unit
    ): ScanSummary = coroutineScope {
        val parts = localIp.split(".")
        if (parts.size != 4) return@coroutineScope ScanSummary(0, false)
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        val selfLastOctet = parts[3].toIntOrNull()
        val targets = (1..254).filter { it != selfLastOctet }
        val total = targets.size

        val semaphore = Semaphore(MAX_CONCURRENCY)
        val done = AtomicInteger(0)
        val blocked = AtomicBoolean(false)
        val foundIps = mutableSetOf<String>()
        val foundLock = Any()

        // Pass 1: Fast primary port (8765) sweep across the entire /24 subnet
        val primaryResults = targets.map { octet ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val ip = "$prefix.$octet"
                    val peer = probeSingleSocket(ip, PRIMARY_PORT, localDeviceId, CONNECT_TIMEOUT_MS) {
                        blocked.set(true)
                    }
                    val count = done.incrementAndGet()
                    if (count % 12 == 0 || count == total) {
                        onProgress(((count * 100) / total).coerceIn(1, 100))
                    }
                    if (peer != null) {
                        synchronized(foundLock) { foundIps.add(ip) }
                        onPeerFound(peer)
                        true
                    } else {
                        false
                    }
                }
            }
        }.awaitAll()

        var foundTotal = primaryResults.count { it }

        // Pass 2: Quick secondary ports check (skipping blocked network or already-found hosts)
        if (!blocked.get()) {
            val remaining = targets.filter { octet ->
                val ip = "$prefix.$octet"
                synchronized(foundLock) { !foundIps.contains(ip) }
            }
            val secondaryFound = remaining.map { octet ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val ip = "$prefix.$octet"
                        for (port in SECONDARY_PORTS) {
                            val peer = probeSingleSocket(ip, port, localDeviceId, 450) {
                                blocked.set(true)
                            }
                            if (peer != null) {
                                onPeerFound(peer)
                                return@withPermit true
                            }
                            if (blocked.get()) break
                        }
                        false
                    }
                }
            }.awaitAll().count { it }
            foundTotal += secondaryFound
        }

        ScanSummary(foundCount = foundTotal, blockedByPermission = blocked.get())
    }

    suspend fun probeKnownHost(
        host: String,
        port: Int,
        localDeviceId: String,
        onPeerFound: (NearbyPeer) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        if (host.isBlank() || host == "127.0.0.1") return@withContext false
        val ports = (listOf(port, PRIMARY_PORT) + SECONDARY_PORTS).distinct().filter { it > 0 }
        for (p in ports) {
            val peer = probeSingleSocket(host, p, localDeviceId, 1000) {}
            if (peer != null) {
                onPeerFound(peer)
                return@withContext true
            }
        }
        false
    }

    private fun probeSingleSocket(
        ip: String,
        port: Int,
        localDeviceId: String,
        timeoutMs: Int,
        onEperm: () -> Unit
    ): NearbyPeer? {
        return try {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.soTimeout = READ_TIMEOUT_MS
                socket.connect(InetSocketAddress(ip, port), timeoutMs)

                val request = "GET /api/ping HTTP/1.1\r\nHost: $ip:$port\r\nConnection: close\r\n\r\n"
                val out = socket.getOutputStream()
                out.write(request.toByteArray(StandardCharsets.ISO_8859_1))
                out.flush()

                val raw = socket.getInputStream().bufferedReader(StandardCharsets.UTF_8).use {
                    val buf = CharArray(2048)
                    val sb = StringBuilder()
                    var n: Int
                    while (it.read(buf).also { read -> n = read } != -1 && sb.length < 4096) {
                        sb.append(buf, 0, n)
                    }
                    sb.toString()
                }

                if (!raw.startsWith("HTTP/1.") || !raw.contains(" 200")) return null
                val body = raw.substringAfter("\r\n\r\n", "").trim()
                if (!body.startsWith("{")) return null

                val json = JSONObject(body)
                if (json.optString("app") != "VeloShare") return null
                val remoteId = json.optString("id", "$ip:$port")
                if (remoteId.isBlank() || remoteId == localDeviceId) return null

                NearbyPeer(
                    id = remoteId,
                    name = json.optString("name").ifBlank { "Dispositivo VeloShare" },
                    host = ip,
                    port = json.optInt("port", port).takeIf { it > 0 } ?: port,
                    platform = json.optString("platform").ifBlank { "Android" }
                )
            }
        } catch (t: Throwable) {
            val msg = t.message?.lowercase() ?: ""
            if (msg.contains("eperm") || msg.contains("permission denied")) {
                onEperm()
            }
            null
        }
    }
}
