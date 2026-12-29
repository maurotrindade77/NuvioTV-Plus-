package com.nuvio.tv.ui.screens.livetv

import android.content.Context
import androidx.lifecycle.ViewModel
import com.nuvio.tv.core.network.withAppDns
import com.nuvio.tv.data.local.LiveScope
import com.nuvio.tv.data.local.liveOrigin
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

internal const val MINUTE = 60000L
internal data class Schedule(
    val events: List<SportsEvent> = emptyList(), val updated: Long = 0, val retry: Long = 0,
    val unavailable: Boolean = false, val tag: String? = null,
)

internal fun retryDelay(header: String?, now: Long): Long {
    val raw = header?.trim() ?: return 0
    return raw.toLongOrNull()?.coerceIn(0, Long.MAX_VALUE/2000)?.times(1000)
        ?: runCatching { ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now }
            .getOrDefault(0).coerceAtLeast(0)
}

internal class SportsBudget(
    val attempts: MutableList<Long> = mutableListOf(), var next: Long = 0, var failures: Int = 0,
) {
    fun reserve(now: Long): Boolean {
        attempts.removeAll { it <= now - 60 * MINUTE }
        if (attempts.size >= 6) next = maxOf(next, attempts.first() + 60 * MINUTE)
        if (now < next) return false
        attempts += now
        next = now + 5 * MINUTE
        return true
    }
    fun failure(now: Long, wait: Long) {
        next = now + maxOf((5L shl failures.coerceIn(0, 4)) * MINUTE, wait.coerceIn(0, Long.MAX_VALUE/2))
        failures = minOf(failures + 1, 5)
    }
}

internal class ScheduleCache(private val budget: SportsBudget, private val save: () -> Unit) {
    private val lock = Mutex()
    private var snapshot = Schedule()

    // One public guide per installation. Never cache profile mappings, URLs or credentials.
    suspend fun get(now: Long, client: OkHttpClient, request: Request): Schedule = lock.withLock {
        if (now < snapshot.retry) return snapshot
        if (!budget.reserve(now)) return snapshot.copy(retry = budget.next, unavailable = true)
        save()
        var wait = 0L
        try {
            val req = request.newBuilder().apply {
                snapshot.tag?.let { header("If-None-Match", it) }
            }.build()
            client.newCall(req).execute().use { response ->
                wait = retryDelay(response.header("Retry-After"), now)
                val same = response.code == 304 && snapshot.tag != null
                require(same || response.code == 200)
                val events = if (same) snapshot.events else readSports(checkNotNull(response.body).byteStream(), now)
                val ttl = if (events.isEmpty()) 30 else 10
                val tag = if (same) snapshot.tag else response.header("ETag")?.takeIf { it.length <= 200 }
                budget.failures = 0
                budget.next = 0
                snapshot = Schedule(events, now, now + ttl * MINUTE, tag = tag)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            budget.failure(now, wait)
            snapshot = snapshot.copy(retry = budget.next, unavailable = true)
        } finally { save() }
        snapshot
    }
}

internal interface SportsSource {
    suspend fun enabled(scope: LiveScope): Boolean
    suspend fun change(scope: LiveScope, value: Boolean)
    suspend fun load(scope: LiveScope): Schedule
}

@Singleton
internal class SportsSchedule @Inject constructor(@ApplicationContext context: Context) : SportsSource {
    private val prefs by lazy { context.getSharedPreferences("sports_schedule_v1", Context.MODE_PRIVATE) }
    private val client by lazy {
        OkHttpClient.Builder().withAppDns().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(25, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                // OkHttp may otherwise automatically repeat a 503 with Retry-After 0.
                val response = chain.proceed(chain.request())
                if (response.code == 503 && response.header("Retry-After") == "0")
                    response.newBuilder().removeHeader("Retry-After").build() else response
            }.build()
    }
    private val request = Request.Builder()
        .url("https://raw.githubusercontent.com/riverpso/epg/main/epg-claro.br.xml.gz")
        .header("Accept-Encoding", "identity").build()
    private val cache by lazy {
        val budget = SportsBudget(prefs.getString("times", null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }.toMutableList(),
            prefs.getLong("next", 0L), prefs.getInt("errors", 0))
        ScheduleCache(budget) {
            prefs.edit().putString("times", budget.attempts.joinToString(","))
                .putLong("next", budget.next).putInt("errors", budget.failures).commit()
        }
    }

    private fun key(scope: LiveScope) = liveOrigin("sports/${scope.account}/${scope.profile}/${scope.binding}")
    override suspend fun enabled(scope: LiveScope) = withContext(Dispatchers.IO) { prefs.getBoolean(key(scope), false) }
    override suspend fun change(scope: LiveScope, value: Boolean) = withContext(Dispatchers.IO) {
        prefs.edit().putBoolean(key(scope), value).apply()
    }
    override suspend fun load(scope: LiveScope) = withContext(Dispatchers.IO) {
        if (enabled(scope)) cache.get(System.currentTimeMillis(), client, request) else Schedule()
    }
}

@HiltViewModel
internal class SportsViewModel @Inject constructor(val schedule: SportsSchedule) : ViewModel()
