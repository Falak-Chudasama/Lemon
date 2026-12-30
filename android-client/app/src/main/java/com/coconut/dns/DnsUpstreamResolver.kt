package com.coconut.dns

import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.Network
import android.os.CancellationSignal
import com.coconut.data.DnsConfigurationEntity
import com.coconut.data.DnsProtocol
import com.coconut.data.DnsServerEntity
import com.coconut.data.DnsServerRole
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

data class DnsUpstreamPreset(
    val id: String,
    val displayName: String,
    val description: String,
    val primaryIp: String,
    val secondaryIp: String?,
    val hostname: String,
    val dotPort: Int = 853,
    val dohUrl: String = "",
    val supportsDoT: Boolean = true,
    val supportsDoH: Boolean = true
)

object DnsUpstreamPresets {
    val PRESETS = listOf(
        DnsUpstreamPreset(
            id = "SYSTEM",
            displayName = "System Default",
            description = "Use physical network default DNS provider",
            primaryIp = "",
            secondaryIp = null,
            hostname = "",
            supportsDoT = false,
            supportsDoH = false
        ),
        DnsUpstreamPreset(
            id = "ADGUARD_DEFAULT",
            displayName = "AdGuard Default",
            description = "dns.adguard-dns.com — Ad & tracker blocking",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15",
            hostname = "dns.adguard-dns.com",
            dotPort = 853,
            dohUrl = "https://dns.adguard-dns.com/dns-query"
        ),
        DnsUpstreamPreset(
            id = "ADGUARD_FAMILY",
            displayName = "AdGuard Family",
            description = "family.adguard-dns.com — Family protection & SafeSearch",
            primaryIp = "94.140.14.15",
            secondaryIp = "94.140.15.16",
            hostname = "family.adguard-dns.com",
            dotPort = 853,
            dohUrl = "https://family.adguard-dns.com/dns-query"
        ),
        DnsUpstreamPreset(
            id = "CLEANBROWSING_FAMILY",
            displayName = "CleanBrowsing Family",
            description = "family-filter-dns.cleanbrowsing.org — Filters adult content",
            primaryIp = "185.228.168.168",
            secondaryIp = "185.228.169.168",
            hostname = "family-filter-dns.cleanbrowsing.org",
            dotPort = 853,
            dohUrl = "https://doh.cleanbrowsing.org/doh/family-filter/"
        ),
        DnsUpstreamPreset(
            id = "CLOUDFLARE",
            displayName = "Cloudflare (1.1.1.1)",
            description = "High-speed privacy-first resolver",
            primaryIp = "1.1.1.1",
            secondaryIp = "1.0.0.1",
            hostname = "one.one.one.one",
            dotPort = 853,
            dohUrl = "https://cloudflare-dns.com/dns-query"
        ),
        DnsUpstreamPreset(
            id = "GOOGLE",
            displayName = "Google Public DNS",
            description = "Fast, resilient global DNS",
            primaryIp = "8.8.8.8",
            secondaryIp = "8.8.4.4",
            hostname = "dns.google",
            dotPort = 853,
            dohUrl = "https://dns.google/dns-query"
        ),
        DnsUpstreamPreset(
            id = "CUSTOM",
            displayName = "Custom Upstream",
            description = "Custom IP, DoT hostname, or DoH URL",
            primaryIp = "",
            secondaryIp = null,
            hostname = "",
            dotPort = 853,
            dohUrl = ""
        )
    )

    fun getPreset(id: String): DnsUpstreamPreset {
        return PRESETS.firstOrNull { it.id == id } ?: PRESETS.first()
    }
}

data class DnsServerTelemetry(
    val latencyMs: Long = -1L,
    val lastError: String? = null,
    val lastCheckedAt: Long = 0L,
    val blockedCount: Long = 0L
)

class DnsUpstreamResolver(
    private val executor: Executor
) {
    private val fanoutExecutor = Executors.newFixedThreadPool(16)

    /**
     * Parallel Multi-DNS Fan-Out Engine with Block-Wins Consensus.
     * Queries ALL active FILTER servers concurrently:
     * - The instant ANY active FILTER server returns a block response (NXDOMAIN, REFUSED,
     *   0.0.0.0, 127.0.0.1, ::, ::1), Lemon returns synthetic NXDOMAIN immediately.
     * - Otherwise returns the fastest valid ALLOW response once remaining servers complete
     *   or the short consensus deadline expires.
     * - If all FILTER servers fail/timeout (or none active), tries FALLBACK servers,
     *   then Android's native system resolver on the physical network.
     */
    fun resolveConsensus(
        query: ParsedDnsQuery,
        activeServers: List<DnsServerEntity>,
        legacyConfig: DnsConfigurationEntity?,
        physicalNetwork: Network?,
        connectivityManager: ConnectivityManager,
        onSuccess: (ByteArray) -> Unit,
        onError: (Exception) -> Unit,
        onTelemetry: (serverId: String, latencyMs: Long, blocked: Boolean, error: String?) -> Unit = { _, _, _, _ -> }
    ) {
        val network = physicalNetwork ?: connectivityManager.activeNetwork
        if (network == null) {
            onError(IllegalStateException("No physical network available for DNS upstream"))
            return
        }

        val enabled = activeServers.filter { it.isEnabled }
        if (enabled.isEmpty()) {
            // Fall back to legacy single-upstream resolver if user disabled all servers
            resolve(query, legacyConfig, network, connectivityManager, onSuccess, onError)
            return
        }

        val filterServers = enabled.filter { it.role != DnsServerRole.FALLBACK }
        val fallbackServers = enabled.filter { it.role == DnsServerRole.FALLBACK }

        executor.execute {
            if (filterServers.isNotEmpty()) {
                val answered = AtomicBoolean(false)
                val firstAllow = AtomicReference<ByteArray?>(null)
                val remaining = AtomicInteger(filterServers.size)
                val latch = CountDownLatch(1)

                for (server in filterServers) {
                    fanoutExecutor.execute {
                        val started = System.currentTimeMillis()
                        try {
                            val resp = resolveSingleServer(query.rawDnsPayload, server, network, timeoutMs = 2200)
                            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                            val isBlocked = isBlockedDnsResponse(resp)
                            onTelemetry(server.id, latency, isBlocked, null)
                            if (isBlocked) {
                                if (answered.compareAndSet(false, true)) {
                                    onSuccess(DnsPacketParser.buildNxDomainResponse(query))
                                    latch.countDown()
                                }
                            } else {
                                firstAllow.compareAndSet(null, resp)
                            }
                        } catch (e: Exception) {
                            onTelemetry(server.id, -1L, false, e.message ?: "timeout")
                        } finally {
                            if (remaining.decrementAndGet() == 0) {
                                latch.countDown()
                            }
                        }
                    }
                }

                // Wait for either an immediate block decision OR all filter servers finishing (max 2.3s)
                latch.await(2300, TimeUnit.MILLISECONDS)

                if (answered.get()) return@execute

                val allowResp = firstAllow.get()
                if (allowResp != null && answered.compareAndSet(false, true)) {
                    onSuccess(allowResp)
                    return@execute
                }
            }

            // All FILTER servers failed/timed out (or only FALLBACK servers exist): race FALLBACK servers
            if (fallbackServers.isNotEmpty()) {
                val answered = AtomicBoolean(false)
                val latch = CountDownLatch(1)
                val remaining = AtomicInteger(fallbackServers.size)
                for (server in fallbackServers) {
                    fanoutExecutor.execute {
                        val started = System.currentTimeMillis()
                        try {
                            val resp = resolveSingleServer(query.rawDnsPayload, server, network, timeoutMs = 2500)
                            val latency = (System.currentTimeMillis() - started).coerceAtLeast(1L)
                            val isBlocked = isBlockedDnsResponse(resp)
                            onTelemetry(server.id, latency, isBlocked, null)
                            if (answered.compareAndSet(false, true)) {
                                val finalBytes = if (isBlocked) DnsPacketParser.buildNxDomainResponse(query) else resp
                                onSuccess(finalBytes)
                                latch.countDown()
                            }
                        } catch (e: Exception) {
                            onTelemetry(server.id, -1L, false, e.message ?: "timeout")
                        } finally {
                            if (remaining.decrementAndGet() == 0) latch.countDown()
                        }
                    }
                }
                latch.await(2600, TimeUnit.MILLISECONDS)
                if (answered.get()) return@execute
            }

            // Final safety net: native Android system resolver on physical network
            queryViaSystemResolver(query, network, onSuccess, onError)
        }
    }

    private fun resolveSingleServer(
        dnsPayload: ByteArray,
        server: DnsServerEntity,
        network: Network,
        timeoutMs: Int
    ): ByteArray {
        val rawEndpoint = server.endpoint.trim()
        val ip = server.primaryIp.trim()
        return when (server.protocol.uppercase()) {
            DnsProtocol.DOH -> {
                val url = if (rawEndpoint.startsWith("http")) rawEndpoint else "https://$rawEndpoint/dns-query"
                try {
                    resolveViaDoH(dnsPayload, url, ip.ifBlank { null }, network, timeoutMs)
                } catch (e: Exception) {
                    if (server.secondaryIp.isNotBlank()) {
                        forwardUdpDnsDirect(dnsPayload, server.secondaryIp.trim(), 53, network, timeoutMs)
                    } else throw e
                }
            }
            DnsProtocol.DOT -> {
                val hostname = rawEndpoint.removePrefix("tls://").substringBefore(":").substringBefore("/")
                // Pass empty IP when none is configured so resolveViaDoT bootstraps via the physical network (avoids VPN loop)
                val targetIp = ip.takeIf { it.isNotBlank() && it != hostname } ?: ""
                try {
                    resolveViaDoT(dnsPayload, targetIp, hostname, server.port.takeIf { it > 0 } ?: 853, network, timeoutMs)
                } catch (e: Exception) {
                    if (server.secondaryIp.isNotBlank()) {
                        resolveViaDoT(dnsPayload, server.secondaryIp.trim(), hostname, server.port.takeIf { it > 0 } ?: 853, network, timeoutMs)
                    } else throw e
                }
            }
            else -> {
                val targetIp = ip.ifBlank { rawEndpoint }
                val port = server.port.takeIf { it > 0 } ?: 53
                try {
                    forwardUdpDnsDirect(dnsPayload, targetIp, port, network, timeoutMs)
                } catch (e: Exception) {
                    if (server.secondaryIp.isNotBlank()) {
                        forwardUdpDnsDirect(dnsPayload, server.secondaryIp.trim(), port, network, timeoutMs)
                    } else throw e
                }
            }
        }
    }

    /**
     * Detects RFC 1035 / sinkhole block responses from any upstream DNS resolver:
     * - RCODE == 3 (NXDOMAIN)
     * - RCODE == 5 (REFUSED)
     * - A record equal to 0.0.0.0 or 127.0.0.1 (common AdGuard/Pi-hole/CleanBrowsing sinkhole)
     * - AAAA record equal to :: or ::1
     */
    fun isBlockedDnsResponse(packet: ByteArray): Boolean {
        if (packet.size < 12) return false
        val flagsLo = packet[3].toInt() and 0xFF
        val rcode = flagsLo and 0x0F
        if (rcode == 3 || rcode == 5) return true

        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (anCount <= 0) return false

        var offset = 12
        // Skip questions
        for (i in 0 until qdCount) {
            offset = skipDnsName(packet, offset)
            if (offset < 0 || offset + 4 > packet.size) return false
            offset += 4
        }
        // Inspect answers for sinkhole IPs
        for (i in 0 until anCount) {
            offset = skipDnsName(packet, offset)
            if (offset < 0 || offset + 10 > packet.size) return false
            val rtype = ((packet[offset].toInt() and 0xFF) shl 8) or (packet[offset + 1].toInt() and 0xFF)
            val rdlen = ((packet[offset + 8].toInt() and 0xFF) shl 8) or (packet[offset + 9].toInt() and 0xFF)
            offset += 10
            if (offset + rdlen > packet.size) return false
            if (rtype == 1 && rdlen == 4) { // A
                val b0 = packet[offset].toInt() and 0xFF
                val b1 = packet[offset + 1].toInt() and 0xFF
                val b2 = packet[offset + 2].toInt() and 0xFF
                val b3 = packet[offset + 3].toInt() and 0xFF
                if ((b0 == 0 && b1 == 0 && b2 == 0 && b3 == 0) ||
                    (b0 == 127 && b1 == 0 && b2 == 0 && b3 == 1)
                ) {
                    return true
                }
            } else if (rtype == 28 && rdlen == 16) { // AAAA
                var allZero = true
                for (j in 0 until 15) {
                    if (packet[offset + j].toInt() != 0) {
                        allZero = false
                        break
                    }
                }
                val last = packet[offset + 15].toInt() and 0xFF
                if (allZero && (last == 0 || last == 1)) {
                    return true
                }
            }
            offset += rdlen
        }
        return false
    }

    private fun skipDnsName(packet: ByteArray, start: Int): Int {
        var idx = start
        while (idx < packet.size) {
            val len = packet[idx].toInt() and 0xFF
            if (len == 0) return idx + 1
            if ((len and 0xC0) == 0xC0) return idx + 2
            idx += 1 + len
        }
        return -1
    }

    /**
     * Resolves DNS query upstream using the configured provider policy.
     * Always routes through the physical network (protecting against VPN routing loops).
     * Supports Plaintext UDP (port 53), DNS-over-TLS (DoT, port 853), and DNS-over-HTTPS (DoH, port 443).
     * Applies primary provider first, falling back to secondary and system resolver if primary fails.
     */
    fun resolve(
        query: ParsedDnsQuery,
        config: DnsConfigurationEntity?,
        physicalNetwork: Network?,
        connectivityManager: ConnectivityManager,
        onSuccess: (ByteArray) -> Unit,
        onError: (Exception) -> Unit
    ) {
        val network = physicalNetwork ?: connectivityManager.activeNetwork
        if (network == null) {
            onError(IllegalStateException("No physical network available for DNS upstream"))
            return
        }

        val providerId = config?.primaryUpstream ?: "SYSTEM"
        if (providerId == "SYSTEM" || providerId.isBlank()) {
            queryViaSystemResolver(query, network, onSuccess, onError)
            return
        }

        val preset = DnsUpstreamPresets.getPreset(providerId)
        val protocol = config?.upstreamProtocol ?: "UDP"

        val primaryTargetIp = if (providerId == "CUSTOM") config?.customUpstreamEndpoint?.trim() ?: "" else preset.primaryIp
        val secondaryTargetIp = if (providerId == "CUSTOM") config?.secondaryUpstream?.trim() ?: "" else (preset.secondaryIp ?: "")
        val hostname = preset.hostname.ifBlank { primaryTargetIp }
        val dohUrl = preset.dohUrl.ifBlank {
            if (providerId == "CUSTOM" && config?.customUpstreamEndpoint?.startsWith("http") == true) {
                config.customUpstreamEndpoint
            } else ""
        }

        executor.execute {
            try {
                val response = when (protocol.uppercase()) {
                    "DOT" -> {
                        resolveViaDoT(query.rawDnsPayload, primaryTargetIp, hostname, preset.dotPort, network)
                    }
                    "DOH" -> {
                        if (dohUrl.isNotBlank()) {
                            resolveViaDoH(query.rawDnsPayload, dohUrl, primaryTargetIp, network)
                        } else {
                            forwardUdpDnsDirect(query.rawDnsPayload, primaryTargetIp, 53, network, 3000)
                        }
                    }
                    else -> { // "UDP" or plaintext
                        forwardUdpDnsDirect(query.rawDnsPayload, primaryTargetIp, 53, network, 3000)
                    }
                }
                onSuccess(response)
            } catch (_: Exception) {
                // Secondary Failover
                if (secondaryTargetIp.isNotBlank()) {
                    try {
                        val secondaryResponse = when (protocol.uppercase()) {
                            "DOT" -> resolveViaDoT(query.rawDnsPayload, secondaryTargetIp, hostname, preset.dotPort, network)
                            "DOH" -> if (dohUrl.isNotBlank()) resolveViaDoH(query.rawDnsPayload, dohUrl, secondaryTargetIp, network)
                                     else forwardUdpDnsDirect(query.rawDnsPayload, secondaryTargetIp, 53, network, 3000)
                            else -> forwardUdpDnsDirect(query.rawDnsPayload, secondaryTargetIp, 53, network, 3000)
                        }
                        onSuccess(secondaryResponse)
                        return@execute
                    } catch (_: Exception) {}
                }

                // Final Fallback: try native system resolver
                queryViaSystemResolver(query, network, onSuccess, onError)
            }
        }
    }

    /**
     * Resolves a DNS query via DNS-over-TLS (DoT, RFC 7858).
     * Binds socket to physical network before TLS handshake, validates TLS certificates,
     * verifies SNI hostname, and formats RFC 7858 2-byte length-prefixed frames.
     */
    fun resolveViaDoT(
        dnsPayload: ByteArray,
        ipAddress: String,
        hostname: String,
        port: Int,
        network: Network,
        timeoutMs: Int = 3000
    ): ByteArray {
        val targetIp = if (ipAddress.isNotBlank()) {
            ipAddress
        } else {
            // Bootstrap resolution via physical network
            network.getAllByName(hostname).firstOrNull()?.hostAddress
                ?: throw IOException("Bootstrap resolution failed for $hostname")
        }

        val plainSocket = Socket()
        try {
            // CRUCIAL: Bind socket to physical network so TLS handshake bypasses VPN TUN
            network.bindSocket(plainSocket)
            plainSocket.connect(InetSocketAddress(targetIp, port), timeoutMs)
            plainSocket.soTimeout = timeoutMs

            val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val sslSocket = sslFactory.createSocket(plainSocket, hostname, port, true) as SSLSocket

            // Configure SNI hostname
            val sslParams = sslSocket.sslParameters
            sslParams.serverNames = listOf(SNIHostName(hostname))
            sslSocket.sslParameters = sslParams

            // Perform TLS handshake and certificate validation
            sslSocket.startHandshake()

            // Verify hostname matches certificate CN / SAN
            val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
            if (!verifier.verify(hostname, sslSocket.session)) {
                throw SSLPeerUnverifiedException("DoT hostname verification failed for $hostname")
            }

            // Write RFC 7858 2-byte length-prefixed query
            val outStream = DataOutputStream(sslSocket.outputStream)
            outStream.writeShort(dnsPayload.size)
            outStream.write(dnsPayload)
            outStream.flush()

            // Read RFC 7858 2-byte length-prefixed response
            val inStream = DataInputStream(sslSocket.inputStream)
            val respLen = inStream.readUnsignedShort()
            val response = ByteArray(respLen)
            inStream.readFully(response)

            return response
        } finally {
            try { plainSocket.close() } catch (_: Exception) {}
        }
    }

    /**
     * Resolves a DNS query via DNS-over-HTTPS (DoH, RFC 8484).
     * Uses HTTPS POST with application/dns-message wire format bound to physical network.
     */
    fun resolveViaDoH(
        dnsPayload: ByteArray,
        dohUrl: String,
        bootstrapIp: String?,
        network: Network,
        timeoutMs: Int = 3000
    ): ByteArray {
        val url = URL(dohUrl)
        val connection = network.openConnection(url) as HttpsURLConnection
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/dns-message")
            connection.setRequestProperty("Accept", "application/dns-message")
            connection.doOutput = true

            // Send raw query bytes in request body
            connection.outputStream.use { out ->
                out.write(dnsPayload)
                out.flush()
            }

            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("DoH upstream returned HTTP $responseCode")
            }

            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Sends DNS query directly to target upstream IP via UDP DatagramSocket
     * explicitly bound to the physical network so it never loops back into the VPN interface.
     */
    fun forwardUdpDnsDirect(
        dnsPayload: ByteArray,
        ipAddress: String,
        port: Int,
        network: Network,
        timeoutMs: Int = 3000
    ): ByteArray {
        val socket = DatagramSocket()
        try {
            network.bindSocket(socket)
            socket.soTimeout = timeoutMs

            val destAddress = InetAddress.getByName(ipAddress)
            val sendPacket = DatagramPacket(dnsPayload, dnsPayload.size, destAddress, port)
            socket.send(sendPacket)

            val receiveBuf = ByteArray(4096)
            val receivePacket = DatagramPacket(receiveBuf, receiveBuf.size)
            socket.receive(receivePacket)

            val result = ByteArray(receivePacket.length)
            System.arraycopy(receivePacket.data, 0, result, 0, receivePacket.length)
            return result
        } finally {
            socket.close()
        }
    }

    private fun queryViaSystemResolver(
        query: ParsedDnsQuery,
        network: Network,
        onSuccess: (ByteArray) -> Unit,
        onError: (Exception) -> Unit
    ) {
        val cancellationSignal = CancellationSignal()
        try {
            DnsResolver.getInstance().rawQuery(
                network,
                query.rawDnsPayload,
                DnsResolver.FLAG_NO_CACHE_LOOKUP,
                executor,
                cancellationSignal,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        onSuccess(answer)
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        onError(error)
                    }
                }
            )
        } catch (e: Exception) {
            onError(e)
        }
    }

    /**
     * Connectivity and latency test for an upstream provider.
     */
    fun testProviderConnectivity(
        ipAddress: String,
        network: Network?,
        connectivityManager: ConnectivityManager
    ): Long {
        val net = network ?: connectivityManager.activeNetwork ?: return -1L
        val testDomain = "google.com"
        val queryBytes = DnsPacketParser.buildTestDnsQuery(testDomain)
        val startTime = System.currentTimeMillis()
        return try {
            val response = forwardUdpDnsDirect(queryBytes, ipAddress, 53, net, timeoutMs = 2500)
            if (response.isNotEmpty()) {
                System.currentTimeMillis() - startTime
            } else {
                -1L
            }
        } catch (_: Exception) {
            -1L
        }
    }
}
