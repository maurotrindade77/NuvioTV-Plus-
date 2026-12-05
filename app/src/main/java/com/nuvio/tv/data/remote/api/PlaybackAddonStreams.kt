package com.nuvio.tv.data.remote.api

import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.followSourceLookupRedirects
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.local.PlaybackHttpPolicy
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Tag
import retrofit2.http.Url

/** Only the add-on's stream resource uses playback compatibility. Metadata keeps AddonApi. */
@Singleton
class PlaybackAddonStreams @Inject constructor(
    retrofit: Retrofit,
    @Named("addonValidated") validatedClient: OkHttpClient,
    preferences: DeviceLocalPlayerPreferences,
) {
    private val api = createPlaybackAddonApi(retrofit, validatedClient)
    internal val httpMode = preferences.playbackHttpMode

    internal suspend fun getStreams(url: String, policy: PlaybackHttpPolicy? = null): Response<StreamResponseDto> =
        api.getStreamsForPlayback(url, httpMode, policy)
}

internal interface PlaybackAddonApi {
    @GET
    suspend fun getStreams(@Url url: String, @Tag access: MediaHttpAccess): Response<StreamResponseDto>
}

internal fun createPlaybackAddonApi(retrofit: Retrofit, validatedClient: OkHttpClient): PlaybackAddonApi =
    retrofit.newBuilder()
        .client(validatedClient.newBuilder().followSourceLookupRedirects().build())
        .build()
        .create(PlaybackAddonApi::class.java)

internal suspend fun PlaybackAddonApi.getStreamsForPlayback(
    url: String,
    preferences: PlaybackHttpModePreference,
    searchPolicy: PlaybackHttpPolicy? = null,
): Response<StreamResponseDto> {
    val policy = searchPolicy ?: preferences.awaitPolicy()
    fun isCurrent() = preferences.state.value.policy === policy
    if (searchPolicy != null && !isCurrent()) throw CancellationException("Source search HTTP policy changed")
    // A source search precedes playback. It can use saved ALLOW, never a player's temporary consent.
    val permit = if (policy.mode == PlaybackHttpMode.ALLOW) {
        MediaHttpPermit(::isCurrent)
    } else null
    return try {
        getStreams(url, MediaHttpAccess(permit, capturedMode = policy.mode.name, resource = "add-on stream")).also {
            if (searchPolicy != null && !isCurrent()) throw CancellationException("Source search HTTP policy changed")
        }
    } finally {
        permit?.revoke()
    }
}
