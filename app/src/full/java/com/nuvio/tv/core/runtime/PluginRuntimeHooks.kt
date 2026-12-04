package com.nuvio.tv.core.runtime

import android.app.Activity
import android.app.Application
import android.util.Log
import com.lagradost.cloudstream3.AcraApplication
import com.nuvio.tv.NuvioApplication
import org.conscrypt.Conscrypt
import java.security.Security

object PluginRuntimeHooks {
    @Volatile private var application: Application? = null

    fun onApplicationCreate(application: Application) {
        // Defer heavy Conscrypt + baseClient init until a cloudstream extension is
        // actually invoked (player launch / source/plugin screens). On cold start
        // for users who never open those screens, this saves ~50-200ms of native
        // crypto provider setup on the main thread.
        this.application = application
        AcraApplication.context = application
    }

    @Volatile
    private var isCloudstreamInitialized = false

    /**
     * Lazily initialize Conscrypt + the cloudstream baseClient. Safe to call
     * repeatedly; only the first call performs work. Must be invoked before any
     * cloudstream extension code runs (loadExtension / downloadExtension /
     * extension test runners / CloudflareKiller).
     */
    fun ensureCloudstreamInitialized() {
        if (isCloudstreamInitialized) return
        
        synchronized(this) {
            if (isCloudstreamInitialized) return
            val currentApp = checkNotNull(application) { "CloudStream requested before application initialization" }

            try {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
            } catch (e: Exception) {
                Log.w("NuvioApplication", "Failed to install Conscrypt: ${e.message}")
            }

            installManagedCloudstreamHttp(currentApp.cacheDir, NuvioApplication.extensionCookieJar)
            isCloudstreamInitialized = true
        }
    }

    fun onActivityCreate(activity: Activity) {
        AcraApplication.setActivity(activity)
    }

    fun onActivityDestroy() {
        AcraApplication.setActivity(null)
    }
}
