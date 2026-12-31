package com.example.core

import com.example.data.NearbyPeer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL

/**
 * Active TCP /api/ping scanner for local Wi-Fi subnets.
 * Finds VeloShare devices reliably even on Wi-Fi 6 / dual-band routers that block mDNS or UDP broadcast.
 */
object SubnetPeerScanner {

    private val CANDIDATE_PORTS = listOf(8765, 8766, 8767)
    private const val CONNECT_TIMEOUT_MS = 280
    private const val HTTP_TIMEOUT_MS = 900
    private const val MAX_CONCURRENCY = 42

    suspend fun scanSubnet(
        localIp: String,
        localDeviceId: String,
        onPeerFound: (NearbyPeer) -> Unit
    ): Int = coroutineScope {
        val parts = localIp.split(".")
        if (parts.size != 4) return@coroutineScope 0
        val prefix = "${parts[0]}.${parts[1]}.${parts[2]}"
        val selfLastOctet = parts[3].toIntOrNull()

        val semaphore = Semaphore(MAX_CONCURRENCY)
        var foundCount = 0

        val jobs = (1..254)
            .filter { it != selfLastOctet }
            .map { octet ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val ip = "$prefix.$octet"
                        for (port in CANDIDATE_PORTS) {
                            if (isPortOpen(ip, port)) {
                                val peer = probeVeloShare(ip, port, localDeviceId)
                                if (peer != null) {
                                    onPeerFound(peer)
                                    return@withPermit true
                                }
                            }
                        }
                        false
                    }
                }
            }

        foundCount = jobs.awaitAll().count { it }
        foundCount
    }

    suspend fun probeKnownHost(
        host: String,
        port: Int,
        localDeviceId: String,
        onPeerFound: (NearbyPeer) -> Unit
    ): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
        if (host.isBlank() || host == "127.0.0.1") return@withContext false
        val ports = (listOf(port) + CANDIDATE_PORTS).distinct().filter { it > 0 }
        for (p in ports) {
            if (isPortOpen(host, p, 450)) {
                val peer = probeVeloShare(host, p, localDeviceId)
                if (peer != null) {
                    onPeerFound(peer)
                    return@withContext true
                }
            }
        }
        false
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int = CONNECT_TIMEOUT_MS): Boolean {
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }

    private fun probeVeloShare(ip: String, port: Int, localDeviceId: String): NearbyPeer? {
        return runCatching {
            val url = URL("http://$ip:$port/api/ping")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
                useCaches = false
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@runCatching null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            if (json.optString("app") != "VeloShare") return@runCatching null
            val remoteId = json.optString("id", "$ip:$port")
            if (remoteId.isBlank() || remoteId == localDeviceId) return@runCatching null

            NearbyPeer(
                id = remoteId,
                name = json.optString("name").ifBlank { "Dispositivo VeloShare" },
                host = ip,
                port = json.optInt("port", port).takeIf { it > 0 } ?: port,
                platform = json.optString("platform").ifBlank { "Android" }
            )
        }.getOrNull()
    }
}
