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
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class ActiveLanHost(
    val ip: String,
    val hostName: String = ""
)

/**
 * Fast active TCP /api/ping scanner for local Wi-Fi subnets.
 * - Pass 1 sweeps port 8765 across the /24 subnet (~2.7–3.5s with 48 concurrency).
 * - Devices responding with TCP RST (ConnectException) are recorded as live LAN hosts
 *   so Pass 2 only probes secondary ports (8766..8768) on live IPs instead of all 253 IPs.
 */
object SubnetPeerScanner {

    private const val PRIMARY_PORT = 8765
    private val SECONDARY_PORTS = listOf(8766, 8767, 8768)
    private const val CONNECT_TIMEOUT_MS = 500
    private const val READ_TIMEOUT_MS = 900
    private const val MAX_CONCURRENCY = 48
    private const val MAX_OTHER_HOSTS = 20

    data class ScanSummary(
        val foundCount: Int,
        val blockedByPermission: Boolean,
        val otherActiveHosts: List<ActiveLanHost> = emptyList()
    )

    private sealed class ProbeOutcome {
        data class Found(val peer: NearbyPeer) : ProbeOutcome()
        data class Refused(val ip: String) : ProbeOutcome()
        data object None : ProbeOutcome()
    }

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
        val refusedIps = mutableSetOf<String>()
        val lock = Any()

        // Pass 1: Fast primary port (8765) sweep across the entire /24 subnet
        val primaryFound = targets.map { octet ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val ip = "$prefix.$octet"
                    val outcome = probeSingleSocket(ip, PRIMARY_PORT, localDeviceId, CONNECT_TIMEOUT_MS) {
                        blocked.set(true)
                    }
                    val count = done.incrementAndGet()
                    if (count % 10 == 0 || count == total) {
                        onProgress(((count * 100) / total).coerceIn(1, 100))
                    }
                    when (outcome) {
                        is ProbeOutcome.Found -> {
                            synchronized(lock) { foundIps.add(ip) }
                            onPeerFound(outcome.peer)
                            true
                        }
                        is ProbeOutcome.Refused -> {
                            synchronized(lock) { refusedIps.add(ip) }
                            false
                        }
                        ProbeOutcome.None -> false
                    }
                }
            }
        }.awaitAll().count { it }

        var foundTotal = primaryFound

        // Pass 2: Check secondary ports ONLY on live hosts that refused 8765 (finishes in <0.4s)
        val activeToRecheck = synchronized(lock) { refusedIps.filter { !foundIps.contains(it) } }
        val nonVeloShareIps = mutableSetOf<String>()

        if (!blocked.get() && activeToRecheck.isNotEmpty()) {
            val secondaryFound = activeToRecheck.map { ip ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        for (port in SECONDARY_PORTS) {
                            val outcome = probeSingleSocket(ip, port, localDeviceId, 350) {
                                blocked.set(true)
                            }
                            if (outcome is ProbeOutcome.Found) {
                                synchronized(lock) { foundIps.add(ip) }
                                onPeerFound(outcome.peer)
                                return@withPermit true
                            }
                            if (blocked.get()) break
                        }
                        synchronized(lock) { nonVeloShareIps.add(ip) }
                        false
                    }
                }
            }.awaitAll().count { it }
            foundTotal += secondaryFound
        }

        // Best-effort real hostnames (never fabricated) for other active devices on the same Wi-Fi
        val otherHosts = if (nonVeloShareIps.isNotEmpty() && !blocked.get()) {
            nonVeloShareIps
                .sortedBy { it.substringAfterLast(".").toIntOrNull() ?: 999 }
                .take(MAX_OTHER_HOSTS)
                .map { ip ->
                    async(Dispatchers.IO) {
                        val resolvedName = runCatching {
                            val name = InetAddress.getByName(ip).canonicalHostName.orEmpty().trim()
                            if (name.isBlank() || name == ip || name.endsWith(".in-addr.arpa")) "" else name
                        }.getOrDefault("")
                        ActiveLanHost(ip = ip, hostName = resolvedName)
                    }
                }
                .awaitAll()
        } else {
            emptyList()
        }

        ScanSummary(
            foundCount = foundTotal,
            blockedByPermission = blocked.get(),
            otherActiveHosts = otherHosts
        )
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
            val outcome = probeSingleSocket(host, p, localDeviceId, 800) {}
            if (outcome is ProbeOutcome.Found) {
                onPeerFound(outcome.peer)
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
    ): ProbeOutcome {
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

                if (!raw.startsWith("HTTP/1.") || !raw.contains(" 200")) return ProbeOutcome.Refused(ip)
                val body = raw.substringAfter("\r\n\r\n", "").trim()
                if (!body.startsWith("{")) return ProbeOutcome.Refused(ip)

                val json = JSONObject(body)
                if (json.optString("app") != "VeloShare") return ProbeOutcome.Refused(ip)
                val remoteId = json.optString("id", "$ip:$port")
                if (remoteId.isBlank() || remoteId == localDeviceId) return ProbeOutcome.None

                ProbeOutcome.Found(
                    NearbyPeer(
                        id = remoteId,
                        name = json.optString("name").ifBlank { "Dispositivo VeloShare" },
                        host = ip,
                        port = json.optInt("port", port).takeIf { it > 0 } ?: port,
                        platform = json.optString("platform").ifBlank { "Android" }
                    )
                )
            }
        } catch (t: Throwable) {
            val msg = t.message?.lowercase() ?: ""
            when {
                msg.contains("eperm") || msg.contains("permission denied") -> {
                    onEperm()
                    ProbeOutcome.None
                }
                t is ConnectException || msg.contains("econnrefused") || msg.contains("connection refused") -> {
                    ProbeOutcome.Refused(ip)
                }
                else -> ProbeOutcome.None
            }
        }
    }
}
