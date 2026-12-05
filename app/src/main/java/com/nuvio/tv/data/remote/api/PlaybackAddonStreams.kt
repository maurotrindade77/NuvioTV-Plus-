package com.nuvio.tv.data.remote.api

import com.nuvio.tv.core.network.MediaHttpAccess
import com.nuvio.tv.core.network.MediaHttpPermit
import com.nuvio.tv.core.network.followSourceLookupRedirects
import com.nuvio.tv.data.local.DeviceLocalPlayerPreferences
import com.nuvio.tv.data.local.PlaybackHttpMode
import com.nuvio.tv.data.local.PlaybackHttpModePreference
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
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
    private val preferences: DeviceLocalPlayerPreferences,
) {
    private val api = createPlaybackAddonApi(retrofit, validatedClient)

    suspend fun getStreams(url: String): Response<StreamResponseDto> =
        api.getStreamsForPlayback(url, preferences.playbackHttpMode)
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
): Response<StreamResponseDto> {
    val policy = preferences.awaitPolicy()
    // A source search precedes playback. It can use saved ALLOW, never a player's temporary consent.
    val permit = if (policy.mode == PlaybackHttpMode.ALLOW) {
        MediaHttpPermit { preferences.state.value.policy === policy }
    } else null
    return try {
        getStreams(url, MediaHttpAccess(permit, capturedMode = policy.mode.name, resource = "add-on stream"))
    } finally {
        permit?.revoke()
    }
}
