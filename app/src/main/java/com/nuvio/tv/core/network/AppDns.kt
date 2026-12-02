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
        private val createResolver: () -> CloudflareDns = { CloudflareDns.create() }
    ) {
        private var resolver: CloudflareDns? = null
        private var reconnecting: CountDownLatch? = null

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

        val diagnostic = DnsDiagnostic(probe = { resolver().probe() })

        fun test() = diagnostic.start()

        private fun lookupCloudflare(hostname: String): List<InetAddress> {
            val current = resolver()
            return try {
                current.lookup(hostname)
            } catch (failure: CloudflareDns.Unavailable) {
                if (Thread.currentThread().isInterrupted) throw failure
                val replacement = replacementFor(current) ?: throw failure
                replacement.lookup(hostname)
            }
        }

        private fun replacementFor(previous: CloudflareDns): CloudflareDns? {
            val pending = synchronized(this) {
                reconnecting ?: return if (resolver !== previous) resolver() else null
            }
            // A default network can be lost before Android reports its replacement.
            try {
                if (!pending.await(RECONNECT_WAIT_MS, TimeUnit.MILLISECONDS)) return null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
            return synchronized(this) {
                if (reconnecting == null && resolver !== previous) resolver() else null
            }
        }

        @Synchronized
        fun networkChanged(available: Boolean = true) {
            resolver?.close()
            resolver = null
            diagnostic.networkChanged()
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

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences("app_network", Context.MODE_PRIVATE)
        val enabled = preferences.getBoolean(KEY, false)
        preference.value = enabled
        session = Session(enabled)
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        val initialNetwork = connectivity.activeNetwork
        connectivity.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var network = initialNetwork
            private var link = initialNetwork?.let(connectivity::getLinkProperties)

            override fun onAvailable(network: Network) {
                if (this.network == network) return
                this.network = network
                link = null
                session.networkChanged()
            }

            override fun onLost(network: Network) {
                if (this.network != network) return
                this.network = null
                link = null
                session.networkChanged(available = false)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (this.network != network) return
                val previous = link
                link = linkProperties
                if (previous != null && previous != linkProperties) session.networkChanged()
            }
        })
    }

    fun setCloudflarePreference(enabled: Boolean): Boolean {
        val saved = preferences.edit().putBoolean(KEY, enabled).commit()
        if (saved) preference.value = enabled
        return saved
    }

    fun test() = session.test()

    fun configure(builder: OkHttpClient.Builder): OkHttpClient.Builder = builder
        .dns(session.dns)
        .apply {
            // An HTTP proxy can resolve origin names itself, bypassing OkHttp's DNS.
            if (activeCloudflare) proxy(Proxy.NO_PROXY)
        }
}

internal fun OkHttpClient.Builder.withAppDns(): OkHttpClient.Builder = AppDns.configure(this)
