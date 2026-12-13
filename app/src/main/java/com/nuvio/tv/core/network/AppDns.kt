package com.nuvio.tv.core.network

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Dns
import okhttp3.OkHttpClient

/**
 * One choice and one DoH cache per process. The lifetime and preference model is
 * adapted from NvAndroidNetwork in Nuvio Native Legacy by Mauro Trindade, GPL-3.0.
 */
internal object AppDns {
    private const val KEY = "cloudflare_doh"
    private const val RECONNECT_WAIT_MS = 1000L
    private lateinit var preferences: SharedPreferences

    internal class Session(
        val cloudflareEnabled: Boolean,
        systemDns: Dns = Dns.SYSTEM,
        private val createResolver: () -> CloudflareDns = { CloudflareDns.create() },
        private val now: () -> Long = ::monotonicDnsMs,
        private val lookupMs: Long = CloudflareDns.TOTAL_MS,
    ) {
        private var resolver: CloudflareDns? = null
        private var reconnecting: CountDownLatch? = null
        private var generation = 0L

        @Synchronized
        private fun resolver(): CloudflareDns =
            resolver ?: createResolver().also { resolver = it }

        val dns: Dns = IPv4FirstDns(
            if (cloudflareEnabled) {
                object : Dns {
                    override fun lookup(hostname: String) = lookupCloudflare(hostname)
                }
            } else {
                systemDns
            }
        )

        val diagnostic = DnsDiagnostic()

        @Synchronized
        fun test() {
            val started = now()
            val requestedGeneration = generation
            diagnostic.start {
                val current = synchronized(this) {
                    if (requestedGeneration != generation) throw CloudflareDns.GenerationLost()
                    resolver()
                }
                current.probe(started)
            }
        }

        private fun lookupCloudflare(hostname: String): List<InetAddress> {
            val deadline = now() + lookupMs
            val current = resolver()
            return try {
                current.lookup(hostname, deadline)
            } catch (failure: CloudflareDns.GenerationLost) {
                if (Thread.currentThread().isInterrupted) throw failure
                val replacement = replacementFor(current, deadline) ?: throw failure
                replacement.lookup(hostname, deadline)
            }
        }

        private fun replacementFor(previous: CloudflareDns, deadline: Long): CloudflareDns? {
            val pending = synchronized(this) {
                if (now() >= deadline) return null
                reconnecting ?: return if (resolver !== previous) resolver() else null
            }
            // A default network can be lost before Android reports its replacement.
            try {
                val wait = minOf(RECONNECT_WAIT_MS, deadline - now())
                if (wait <= 0 || !pending.await(wait, TimeUnit.MILLISECONDS)) return null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
            return synchronized(this) {
                if (reconnecting == null && resolver !== previous && now() < deadline) resolver() else null
            }
        }

        @Synchronized
        fun networkChanged(available: Boolean = true) {
            diagnostic.networkChanged()
            generation++
            resolver?.close()
            resolver = null
            if (available) {
                reconnecting?.countDown()
                reconnecting = null
            } else if (reconnecting == null) {
                reconnecting = CountDownLatch(1)
            }
        }
    }

    // The application initializes this before constructing its HTTP clients.
    @Volatile private var session = Session(cloudflareEnabled = false)
    private val preference = MutableStateFlow(false)
    val requestedCloudflare = preference.asStateFlow()
    val activeCloudflare get() = session.cloudflareEnabled
    val diagnostic get() = session.diagnostic.snapshots
    private val defaultNetworkEvent = MutableStateFlow<Long?>(null)
    val defaultNetworkChanges = defaultNetworkEvent.asStateFlow()

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences("app_network", Context.MODE_PRIVATE)
        val enabled = preferences.getBoolean(KEY, false)
        preference.value = enabled
        val activeSession = Session(enabled)
        session = activeSession
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        val initialNetwork = connectivity.activeNetwork
        val monitor = DnsDefaultNetwork(
            initialNetwork, initialNetwork?.let(connectivity::getLinkProperties)
        ) { available ->
            activeSession.networkChanged(available)
            defaultNetworkEvent.value = android.os.SystemClock.elapsedRealtime()
        }
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = monitor.available(network)
            override fun onLost(network: Network) = monitor.lost(network)
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) =
                monitor.linkChanged(network, linkProperties)
        })
    }

    fun setCloudflarePreference(enabled: Boolean): Boolean {
        val saved = preferences.edit().putBoolean(KEY, enabled).commit()
        if (saved) preference.value = enabled
        return saved
    }

    fun test() = session.test()

    fun isSessionResolver(dns: Dns) = session.dns === dns

    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder
        .dns(session.dns)
        .apply {
            // An HTTP proxy can resolve origin names itself, bypassing OkHttp's DNS.
            if (activeCloudflare) proxy(Proxy.NO_PROXY)
        }
}

// ConnectivityManager serializes callbacks for a registration. Ignore link
// updates and loss events for a previously replaced default network.
internal class DnsDefaultNetwork<N, L>(
    private var network: N?,
    private var link: L?,
    private val changed: (Boolean) -> Unit,
) {
    fun available(network: N) {
        if (this.network == network) return
        this.network = network
        link = null
        changed(true)
    }

    fun lost(network: N) {
        if (this.network != network) return
        this.network = null
        link = null
        changed(false)
    }

    fun linkChanged(network: N, link: L) {
        if (this.network != network) return
        val previous = this.link
        this.link = link
        if (previous != null && previous != link) changed(true)
    }
}

internal fun OkHttpClient.Builder.withAppDns(): OkHttpClient.Builder = AppDns.configure(this)
