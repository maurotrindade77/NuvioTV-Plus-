package com.nuvio.tv.core.diagnostics

import android.app.Application
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.local.SentrySettingsDataStore
import io.sentry.Sentry
import io.sentry.SentryEvent
import io.sentry.SentryOptions
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

object SentryInitializer {
    private val droppedIssueText = listOf(
        "Large HTTP payload",
        "File IO on Main Thread"
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val observer = SentryPreferenceObserver(scope)
    @Volatile private var active = false

    fun start(application: Application, settings: SentrySettingsDataStore) {
        observer.start(BuildConfig.SENTRY_DSN.isNotBlank(), settings.enabled) { enabled ->
            // Preserve the application thread for SDK integration registration and teardown.
            withContext(Dispatchers.Main) { applyEnabled(application, enabled) }
        }
    }

    private fun applyEnabled(application: Application, enabled: Boolean) {
        if (!enabled) {
            if (Sentry.isEnabled()) {
                Sentry.close()
            }
            active = false
            return
        }

        val dsn = BuildConfig.SENTRY_DSN.trim()
        if (dsn.isBlank()) return
        if (active && Sentry.isEnabled()) return

        SentryAndroid.init(application) { options ->
            options.dsn = dsn
            options.release = "${BuildConfig.APPLICATION_ID}@${BuildConfig.VERSION_NAME}+${BuildConfig.VERSION_CODE}"
            options.environment = BuildConfig.SENTRY_ENVIRONMENT
            options.isSendDefaultPii = false
            options.isAttachScreenshot = false
            options.isAttachViewHierarchy = false
            options.tracesSampleRate = 0.0
            options.setMaxBreadcrumbs(50)
            options.setIgnoredErrors(droppedIssueText)
            options.setIgnoredTransactions(droppedIssueText)
            options.setTraceOptionsRequests(false)
            options.setEnableAutoActivityLifecycleTracing(false)
            options.setEnableTimeToFullDisplayTracing(false)
            options.setEnableFramesTracking(false)
            options.setEnablePerformanceV2(false)
            options.setEnableNetworkEventBreadcrumbs(false)
            options.setReportHistoricalAnrs(false)
            options.setAttachAnrThreadDump(false)
            options.beforeSend = SentryOptions.BeforeSendCallback { event, _ ->
                event.request = null
                event.user = null
                if (shouldDrop(event)) null else event
            }
        }

        Sentry.configureScope { scope ->
            scope.setTag("app.application_id", BuildConfig.APPLICATION_ID)
            scope.setTag("app.flavor", BuildConfig.FLAVOR)
            scope.setTag("app.build_type", BuildConfig.BUILD_TYPE)
            scope.setTag("app.version_name", BuildConfig.VERSION_NAME)
            scope.setTag("app.version_code", BuildConfig.VERSION_CODE.toString())
        }
        active = true
    }

    private fun shouldDrop(event: SentryEvent): Boolean {
        return eventText(event).any { text ->
            droppedIssueText.any { dropped ->
                text.contains(dropped, ignoreCase = true)
            }
        }
    }

    private fun eventText(event: SentryEvent): List<String> {
        val values = mutableListOf<String>()
        event.message?.formatted?.let(values::add)
        event.message?.message?.let(values::add)
        event.logger?.let(values::add)
        event.transaction?.let(values::add)
        event.exceptions?.forEach { exception ->
            exception.type?.let(values::add)
            exception.value?.let(values::add)
        }
        return values
    }
}

internal class SentryPreferenceObserver(private val scope: CoroutineScope) {
    private var job: Job? = null

    @Synchronized
    fun start(configured: Boolean, preference: Flow<Boolean>, apply: suspend (Boolean) -> Unit) {
        if (!configured || job?.isActive == true) return
        job = scope.launch {
            preference.retryWhen { error, _ ->
                if (error !is IOException) return@retryWhen false
                delay(1_000)
                true
            }.distinctUntilChanged().collect { apply(it) }
        }
    }
}
