package com.example.blocker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.FaceDownApp
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local on-device split-tunnel DNS VPN filter modeled on Digital Detox's adult-content blocker.
 * Routes ONLY DNS queries (10.8.0.1:53) through the local TUN interface so normal web/app traffic
 * stays at 100% native speed.
 *
 * - Blocks custom websites, keyword-matched domains, and built-in adult domains immediately (NXDOMAIN).
 * - Forwards all remaining DNS queries via a protect()'d socket to Cloudflare for Families (1.1.1.3)
 *   with OpenDNS FamilyShield (208.67.222.123) fallback, blocking millions of adult domains
 *   automatically across all browsers, incognito tabs, and in-app WebViews without breaking AdMob.
 */
class SafeDnsVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val forwardExecutor = Executors.newFixedThreadPool(4)
    private val writeLock = Any()
    private val running = AtomicBoolean(false)

    private var vpnInterface: ParcelFileDescriptor? = null
    private var readerThread: Thread? = null

    @Volatile private var adultFilterEnabled: Boolean = true
    @Volatile private var customBlockedSites: Set<String> = emptySet()
    @Volatile private var customBlockedKeywords: Set<String> = emptySet()
    @Volatile private var lastBlockedDomain: String = ""
    @Volatile private var lastBlockedCountAtMs: Long = 0L
    @Volatile private var isForegroundPromoted: Boolean = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        promoteToForeground()
        val app = application as? FaceDownApp
        if (app != null) {
            scope.launch {
                app.preferencesRepository.settings.collect { settings ->
                    adultFilterEnabled = settings.safeWebFilterEnabled
                    customBlockedSites = settings.customBlockedSites
                    customBlockedKeywords = settings.customBlockedKeywords
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val inForeground = promoteToForeground()

        if (intent?.action == ACTION_STOP) {
            stopVpn()
            if (inForeground) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            }
            stopSelf()
            return START_NOT_STICKY
        }

        if (!inForeground) {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }

        if (running.compareAndSet(false, true)) {
            startVpnTunnel()
        }
        return START_STICKY
    }

    private fun promoteToForeground(): Boolean {
        if (isForegroundPromoted) return true
        val notification = buildNotification()
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrElse { err ->
            Log.e(TAG, "startForeground failed", err)
            false
        }
        if (ok) isForegroundPromoted = true
        return ok
    }

    private fun startVpnTunnel() {
        val tun = runCatching {
            Builder().apply {
                setSession(getString(R.string.dns_vpn_session_name))
                setMtu(1500)
                addAddress(VPN_CLIENT_IP, 32)
                addDnsServer(VIRTUAL_DNS_IP)
                // Split-tunnel ONLY the virtual DNS endpoint so all regular traffic runs natively.
                addRoute(VIRTUAL_DNS_IP, 32)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setMetered(false)
                }
            }.establish()
        }.getOrElse { err ->
            Log.e(TAG, "Failed to establish DNS VPN", err)
            null
        }

        if (tun == null) {
            running.set(false)
            _isRunning.value = false
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return
        }

        vpnInterface = tun
        _isRunning.value = true

        readerThread = Thread({
            runDnsLoop(tun)
        }, "Focus2Unlock-SafeDnsLoop").apply {
            isDaemon = true
            start()
        }
    }

    private fun runDnsLoop(tun: ParcelFileDescriptor) {
        val input = FileInputStream(tun.fileDescriptor)
        val output = FileOutputStream(tun.fileDescriptor)
        val packet = ByteArray(4096)

        try {
            while (running.get() && !Thread.currentThread().isInterrupted) {
                val length = input.read(packet)
                if (length <= 0) {
                    if (length < 0) break
                    continue
                }

                val query = DnsPacketCodec.parseIpv4DnsQuery(packet, length) ?: continue
                val match = AdultContentFilter.evaluateDomain(
                    domain = query.domain,
                    adultFilterEnabled = adultFilterEnabled,
                    customBlockedSites = customBlockedSites,
                    customBlockedKeywords = customBlockedKeywords
                )

                if (match != null) {
                    val blockedReply = DnsPacketCodec.buildBlockedDnsResponse(query)
                    writeToTun(output, blockedReply)
                    recordBlockedAttempt(query.domain)
                } else {
                    forwardExecutor.execute {
                        forwardDnsQuery(query, output)
                    }
                }
            }
        } catch (err: Exception) {
            if (running.get()) {
                Log.w(TAG, "DNS loop stopped", err)
            }
        } finally {
            stopVpn()
        }
    }

    private fun forwardDnsQuery(query: ParsedDnsQuery, output: FileOutputStream) {
        for (upstreamIp in UPSTREAM_FAMILY_DNS) {
            if (!running.get()) return
            val responseBytes = runCatching {
                DatagramSocket().use { socket ->
                    // Bypass VPN routing so our upstream DNS request never loops back into the TUN.
                    if (!protect(socket)) return@use null
                    socket.soTimeout = 2_500
                    val addr = InetAddress.getByName(upstreamIp)
                    val outPacket = DatagramPacket(
                        query.dnsPayload,
                        query.dnsPayload.size,
                        addr,
                        DNS_PORT
                    )
                    socket.send(outPacket)

                    val replyBuf = ByteArray(4096)
                    val inPacket = DatagramPacket(replyBuf, replyBuf.size)
                    socket.receive(inPacket)
                    replyBuf.copyOfRange(0, inPacket.length)
                }
            }.getOrNull()

            if (responseBytes != null && responseBytes.isNotEmpty()) {
                val ipReply = DnsPacketCodec.wrapUdpIpv4Response(query, responseBytes)
                writeToTun(output, ipReply)
                return
            }
        }
    }

    private fun writeToTun(output: FileOutputStream, bytes: ByteArray) {
        synchronized(writeLock) {
            runCatching {
                output.write(bytes)
                output.flush()
            }
        }
    }

    private fun recordBlockedAttempt(domain: String) {
        val now = System.currentTimeMillis()
        // Deduplicate sub-resource bursts for the same domain within 3 seconds.
        val rootDomain = domain.split('.').takeLast(2).joinToString(".")
        if (rootDomain == lastBlockedDomain && now - lastBlockedCountAtMs < 3_000L) return
        lastBlockedDomain = rootDomain
        lastBlockedCountAtMs = now

        val app = application as? FaceDownApp ?: return
        scope.launch {
            runCatching { app.preferencesRepository.incrementWebBlockedToday(now) }
        }
    }

    private fun stopVpn() {
        running.set(false)
        _isRunning.value = false
        readerThread?.interrupt()
        readerThread = null
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        isForegroundPromoted = false
    }

    override fun onRevoke() {
        stopVpn()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        forwardExecutor.shutdownNow()
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.dns_vpn_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.dns_vpn_channel_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_SETTINGS)
        }
        val pi = PendingIntent.getActivity(
            this,
            301,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_bell)
            .setContentTitle(getString(R.string.dns_vpn_notif_title))
            .setContentText(getString(R.string.dns_vpn_notif_body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        private const val TAG = "SafeDnsVpnService"
        const val CHANNEL_ID = "focus2unlock_safe_dns"
        private const val NOTIFICATION_ID = 3001
        private const val ACTION_STOP = "com.example.blocker.SAFE_DNS_STOP"
        private const val VPN_CLIENT_IP = "10.8.0.2"
        private const val VIRTUAL_DNS_IP = "10.8.0.1"
        private const val DNS_PORT = 53

        // Cloudflare for Families + OpenDNS FamilyShield fallback:
        // blocks adult + malware domains without blocking Google AdMob rewarded ads.
        private val UPSTREAM_FAMILY_DNS = listOf(
            "1.1.1.3",
            "1.0.0.3",
            "208.67.222.123",
            "208.67.220.123"
        )

        const val PRIVATE_DNS_HOSTNAME = "family.adguard-dns.com"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context, SafeDnsVpnService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            if (!_isRunning.value) return
            val intent = Intent(context, SafeDnsVpnService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
