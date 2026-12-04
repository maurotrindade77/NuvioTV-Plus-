package com.nuvio.tv.core.runtime

import android.app.PendingIntent
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException

/** Retires artifacts of the removed self-updater. Run off the main thread. */
internal class LegacyAppUpdateCleanup(
    private val context: Context,
    private val findStatusCallback: (Int) -> PendingIntent? = { sessionId ->
        val flags = PendingIntent.FLAG_NO_CREATE or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
        val legacyIntent = Intent().setClassName(context.packageName, INSTALL_RESULT_RECEIVER)
        // Match the old broadcast token by component and session ID. PendingIntent identity
        // does not include extras; FLAG_NO_CREATE never registers a replacement callback.
        PendingIntent.getBroadcast(context, sessionId, legacyIntent, flags)
    }
) {
    fun run() {
        val packageName = context.packageName
        bestEffort("jobs") {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler != null) {
                for (id in UPDATE_JOB_IDS) {
                    bestEffort("job") {
                        val service = scheduler.getPendingJob(id)?.service
                        if (service?.packageName == packageName && service.className == UPDATE_JOB_SERVICE) {
                            scheduler.cancel(id)
                        }
                    }
                }
            }
        }

        bestEffort("install sessions") {
            val installer = context.packageManager.packageInstaller
            for (session in installer.mySessions) {
                if (session.appPackageName != packageName || session.installerPackageName != packageName) continue
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && session.isStaged) continue
                bestEffort("install session") {
                    val callback = findStatusCallback(session.sessionId)
                    if (callback != null) {
                        installer.abandonSession(session.sessionId)
                        callback.cancel()
                    }
                }
            }
        }

        bestEffort("relaunch marker") {
            if (!context.deleteSharedPreferences("update_relaunch")) {
                throw IOException("Could not remove the legacy relaunch marker")
            }
        }
        bestEffort("update files") {
            remove(File(context.filesDir.canonicalFile, "updates"), allowTree = true)
        }
        for (name in LEGACY_DATASTORE_FILES) {
            bestEffort("update settings") {
                remove(File(context.filesDir.canonicalFile, "datastore/$name"), allowTree = false)
            }
        }
    }

    private fun remove(entry: File, allowTree: Boolean) {
        if (entry.canonicalFile != entry) throw IOException("Legacy path is not within its canonical parent")
        if (!entry.exists()) return
        if (entry.isDirectory) {
            if (!allowTree) throw IOException("Expected a legacy settings file")
            val children = entry.listFiles() ?: throw IOException("Could not list the legacy update directory")
            for (child in children) {
                bestEffort("update file") { remove(child, allowTree = true) }
            }
        }
        if (!entry.delete()) throw IOException("Could not remove a legacy entry")
    }

    private inline fun bestEffort(operation: String, action: () -> Unit) {
        try {
            action()
        } catch (failure: Exception) {
            Log.w(TAG, "Could not retire $operation (${failure.javaClass.simpleName})")
        }
    }

    private companion object {
        const val TAG = "LegacyAppUpdateCleanup"
        const val UPDATE_JOB_SERVICE = "com.nuvio.tv.updater.UpdateJobService"
        const val INSTALL_RESULT_RECEIVER = "com.nuvio.tv.updater.UpdateInstallResultReceiver"
        val UPDATE_JOB_IDS = intArrayOf(10_020, 10_021, 10_022)
        val LEGACY_DATASTORE_FILES = listOf("update_settings.preferences_pb", "update_settings.preferences_pb.tmp")
    }
}
