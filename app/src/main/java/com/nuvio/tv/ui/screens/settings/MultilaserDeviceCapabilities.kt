package com.nuvio.tv.ui.screens.settings

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Process
import android.view.Display
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.network.AppDns
import com.nuvio.tv.core.player.LocalPlaybackCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MEBIBYTE = 1024L * 1024L

private data class DeviceCapabilities(
    val model: String,
    val api: Int,
    val abis: String,
    val processBits: Int,
    val totalRamMiB: Long?,
    val memoryClassMiB: Int?,
    val largeMemoryClassMiB: Int?,
    val heapLimitMiB: Long,
    val interfaceMetrics: String,
    val displayModes: String?,
    val hdrTypes: String?,
)

private fun deviceCapabilities(context: Context): DeviceCapabilities {
    val activity = context.getSystemService(ActivityManager::class.java)
    val memoryInfo = runCatching {
        activity?.let { manager -> ActivityManager.MemoryInfo().also(manager::getMemoryInfo) }
    }.getOrNull()
    val display = runCatching {
        context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
    }.getOrNull()
    val configuration = context.resources.configuration
    return DeviceCapabilities(
        model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
        api = Build.VERSION.SDK_INT,
        abis = Build.SUPPORTED_ABIS.joinToString(),
        processBits = if (Process.is64Bit()) 64 else 32,
        totalRamMiB = memoryInfo?.totalMem?.takeIf { it > 0L }?.div(MEBIBYTE),
        memoryClassMiB = runCatching { activity?.memoryClass }.getOrNull(),
        largeMemoryClassMiB = runCatching { activity?.largeMemoryClass }.getOrNull(),
        heapLimitMiB = Runtime.getRuntime().maxMemory() / MEBIBYTE,
        interfaceMetrics = "${configuration.screenWidthDp} × ${configuration.screenHeightDp} dp · ${configuration.densityDpi} dpi",
        displayModes = runCatching {
            display?.supportedModes?.map {
                "${it.physicalWidth} × ${it.physicalHeight} @ ${it.refreshRate.roundToInt()} Hz"
            }?.distinct()?.joinToString()
        }.getOrNull(),
        hdrTypes = runCatching {
            display?.hdrCapabilities?.supportedHdrTypes?.map {
                when (it) {
                    Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                    Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                    Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                    Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                    else -> it.toString()
                }
            }?.joinToString()
        }.getOrNull(),
    )
}

@Composable
@androidx.annotation.OptIn(UnstableApi::class)
internal fun MultilaserDeviceCapabilities() {
    val context = LocalContext.current.applicationContext
    var expanded by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf<DeviceCapabilities?>(null) }
    SettingsActionRow(
        title = stringResource(R.string.multilaser_capabilities),
        subtitle = stringResource(R.string.multilaser_capabilities_subtitle),
        onClick = { expanded = !expanded },
    )
    if (!expanded) return

    LaunchedEffect(context) {
        if (device == null) device = withContext(Dispatchers.IO) { deviceCapabilities(context) }
    }

    val latest by LocalPlaybackCapabilities.latest.collectAsState()
    val requestedCloudflare by AppDns.requestedCloudflare.collectAsState()
    val unknown = stringResource(R.string.multilaser_capability_unknown)
    val enabled = stringResource(R.string.multilaser_capability_yes)
    val disabled = stringResource(R.string.multilaser_capability_no)
    val memoryTier = stringResource(
        if (MemoryBudget.isLowRamTier) R.string.multilaser_memory_conservative else R.string.multilaser_memory_standard
    )
    val androidLowRam = when (MemoryBudget.androidLowRam) {
        true -> enabled
        false -> disabled
        null -> unknown
    }
    val engine = when (latest?.path) {
        LocalPlaybackCapabilities.Path.MPV -> "MPV"
        null -> unknown
        else -> "Media3 / ExoPlayer"
    }
    val buffer = when (latest?.path) {
        LocalPlaybackCapabilities.Path.EXO_DEFAULT -> stringResource(R.string.multilaser_memory_standard)
        LocalPlaybackCapabilities.Path.EXO_CUSTOM -> stringResource(R.string.multilaser_buffer_custom)
        LocalPlaybackCapabilities.Path.EXO_NATIVE -> stringResource(R.string.multilaser_buffer_native)
        LocalPlaybackCapabilities.Path.MPV -> "MPV"
        null -> unknown
    }
    val requestedDns = if (requestedCloudflare) "Cloudflare" else stringResource(R.string.multilaser_system_dns)
    val currentDns = if (AppDns.activeCloudflare) "Cloudflare" else stringResource(R.string.multilaser_system_dns)

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val capabilities = device
        if (capabilities == null) {
            CapabilityLine(stringResource(R.string.multilaser_capability_loading))
        } else {
            CapabilityLine(stringResource(R.string.multilaser_device, capabilities.model, capabilities.api))
            CapabilityLine(stringResource(R.string.multilaser_architecture, capabilities.abis, capabilities.processBits))
            CapabilityLine(stringResource(
                R.string.multilaser_memory_values,
                capabilities.totalRamMiB?.toString() ?: unknown,
                capabilities.memoryClassMiB?.toString() ?: unknown,
                capabilities.largeMemoryClassMiB?.toString() ?: unknown,
                capabilities.heapLimitMiB,
            ))
            CapabilityLine(stringResource(
                R.string.multilaser_display,
                capabilities.interfaceMetrics,
                capabilities.displayModes?.ifBlank { unknown } ?: unknown,
                capabilities.hdrTypes?.ifBlank { disabled } ?: unknown,
            ))
        }
        CapabilityLine(stringResource(R.string.multilaser_memory_policy, androidLowRam, memoryTier, MemoryBudget.heapMb))
        CapabilityLine(stringResource(R.string.multilaser_playback_path, engine, latest?.videoDecoder ?: unknown, buffer))
        CapabilityLine(stringResource(R.string.multilaser_dns_state, requestedDns, currentDns))
        if (requestedCloudflare != AppDns.activeCloudflare) {
            CapabilityLine(stringResource(R.string.multilaser_dns_restart))
        }
    }
}

@Composable
private fun CapabilityLine(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.fillMaxWidth().focusable().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}
