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
        private class Handoff(val until: Long) {
            val ready = CountDownLatch(1)
            var nextCheck = until
        }

        private var resolver: CloudflareDns? = null
        private var reconnecting: Handoff? = null
        private var generation = 0L
        private var hasRoute: (() -> Boolean)? = null

        fun watchNetwork(routeAvailable: () -> Boolean, register: () -> Unit) {
            synchronized(this) { hasRoute = routeAvailable }
            try {
                register()
            } catch (_: RuntimeException) {
                // Permissions or Android's callback quota can prevent monitoring.
                // Do not latch the offline state forever. Keep the configured DNS.
                networkChanged()
            }
        }

        private fun recheckRoute(pending: Handoff, diagnosticGeneration: Long? = null) {
            val observedGeneration: Long
            val probe = synchronized(this) {
                val time = now()
                if (reconnecting !== pending || time < pending.nextCheck) return
                if (diagnosticGeneration != null && diagnosticGeneration != generation) return
                observedGeneration = generation
                pending.nextCheck = time + RECONNECT_WAIT_MS
                hasRoute ?: return
            }
            // At most one local connectivity read per second during a gap.
            // Never call Android under the lock or override a newer onLost event.
            val available = try { probe() } catch (_: RuntimeException) { false }
            if (available) synchronized(this) {
                // A second loss preserves the original grace period and latch, but
                // invalidates any Android read already in flight.
                if (reconnecting !== pending || observedGeneration != generation) return
                if (diagnosticGeneration == null) networkChanged() else completeHandoff()
            }
        }

        // All callers hold the session monitor. Never construct a DoH transport during a gap.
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
            val pending = reconnecting
            diagnostic.start {
                // A manual check may be the first action after a missed callback.
                // Recheck off the UI thread without invalidating this same probe.
                if (pending != null) recheckRoute(pending, requestedGeneration)
                val current = synchronized(this) {
                    if (requestedGeneration != generation || reconnecting != null) throw CloudflareDns.GenerationLost()
                    resolver()
                }
                current.probe(started)
            }
        }

        private fun lookupCloudflare(hostname: String): List<InetAddress> {
            val deadline = now() + lookupMs
            val current = synchronized(this) { if (reconnecting == null) resolver() else null }
            if (current == null) {
                // A new lookup between onLost and onAvailable shares the same bounded
                // gate as a lookup that was running when Android withdrew the route.
                CloudflareDns.localAddresses(CloudflareDns.normalize(hostname))?.let { return it }
            } else {
                try {
                    return current.lookup(hostname, deadline)
                } catch (failure: CloudflareDns.GenerationLost) {
                    if (Thread.currentThread().isInterrupted) throw failure
                }
            }
            val replacement = replacementFor(current, deadline) ?: throw CloudflareDns.GenerationLost()
            return replacement.lookup(hostname, deadline)
        }

        private fun replacementFor(previous: CloudflareDns?, deadline: Long): CloudflareDns? {
            val pending = synchronized(this) {
                if (now() >= deadline || Thread.currentThread().isInterrupted) return null
                reconnecting ?: return if (previous == null || resolver !== previous) resolver() else null
            }
            // The one-second grace belongs to the handoff. A prolonged outage must not
            // add the full wait over and over to every new catalog or media lookup.
            try {
                val wait = minOf(deadline, pending.until) - now()
                if (wait <= 0 || !pending.ready.await(wait, TimeUnit.MILLISECONDS)) {
                    if (now() >= deadline) return null
                    recheckRoute(pending)
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
            return synchronized(this) {
                if (reconnecting == null && (previous == null || resolver !== previous) && now() < deadline) resolver() else null
            }
        }

        private fun completeHandoff() {
            reconnecting?.ready?.countDown()
            reconnecting = null
        }

        @Synchronized
        fun networkChanged(available: Boolean = true) {
            diagnostic.networkChanged()
            generation++
            resolver?.close()
            resolver = null
            if (available) {
                completeHandoff()
            } else if (reconnecting == null) {
                reconnecting = Handoff(now() + RECONNECT_WAIT_MS)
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
        activeSession.watchNetwork({ connectivity.activeNetwork != null }) {
            val initialNetwork = connectivity.activeNetwork
            // Starting the TV offline has no preceding onLost callback.
            if (initialNetwork == null && enabled) activeSession.networkChanged(available = false)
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
