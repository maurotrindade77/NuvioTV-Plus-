package com.nuvio.tv.core.runtime

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class LegacyAppUpdateCleanupTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun cleanStateDoesNotCreateOrScheduleAnything() {
        val fixture = Fixture(temporary.newFolder())
        fixture.cleanup.run()
        fixture.cleanup.run()

        assertTrue(fixture.files.list().orEmpty().isEmpty())
        verify(exactly = 0) { fixture.scheduler.cancel(any()) }
        verify(exactly = 0) { fixture.installer.abandonSession(any()) }
        fixture.assertNoUpdaterActions()
    }

    @Test fun enabledLegacyStateIsRemovedIdempotentlyWithoutTouchingOtherData() {
        val fixture = Fixture(temporary.newFolder())
        val privateApk = File(fixture.files, "updates/pending.apk").apply { parentFile!!.mkdirs(); writeText("legacy") }
        val outside = File(fixture.files, "user-keeps.apk").apply { writeText("keep") }
        val unrelated = File(fixture.files, "datastore/profile.preferences_pb").apply { parentFile!!.mkdirs(); writeText("profile") }
        fixture.relaunchMarker.writeText("legacy relaunch request")
        val legacySettings = File(unrelated.parentFile, "update_settings.preferences_pb")
        writeLegacySettings(legacySettings, outside)
        File(unrelated.parentFile, "update_settings.preferences_pb.tmp").writeText("legacy temp")
        fixture.jobs[10_020] = fixture.job("com.nuvio.tv.updater.UpdateJobService")
        fixture.jobs[10_021] = fixture.job("com.nuvio.tv.updater.UpdateJobService")
        fixture.jobs[10_022] = fixture.job("com.nuvio.tv.updater.UpdateJobService")
        fixture.jobs[10_011] = fixture.job("com.nuvio.tv.core.sync.androidtv.TvChannelRefreshJobService")

        fixture.cleanup.run()
        fixture.cleanup.run()

        assertFalse(privateApk.parentFile!!.exists())
        assertFalse(legacySettings.exists())
        assertFalse(File(unrelated.parentFile, "update_settings.preferences_pb.tmp").exists())
        assertFalse(fixture.relaunchMarker.exists())
        assertEquals("profile", unrelated.readText())
        assertEquals("keep", outside.readText())
        assertEquals(setOf(10_011), fixture.jobs.keys)
        for (id in listOf(10_020, 10_021, 10_022)) verify(exactly = 1) { fixture.scheduler.cancel(id) }
        fixture.assertNoUpdaterActions()
    }

    @Test fun onlyOwnPendingSessionsWithAnExactLegacyCallbackAreAbandoned() {
        val fixture = Fixture(temporary.newFolder())
        val callback = mockk<PendingIntent>(relaxed = true)
        fixture.callbacks[20] = callback
        fixture.callbacks[22] = mockk(relaxed = true)
        fixture.callbacks[23] = mockk(relaxed = true)
        fixture.sessions.addAll(listOf(
            fixture.session(20),
            fixture.session(21),
            fixture.session(22, target = "another.app"),
            fixture.session(23, installer = "external.installer")
        ))
        fixture.jobs[10_020] = fixture.job("com.nuvio.tv.core.sync.androidtv.TvChannelRefreshJobService")

        fixture.cleanup.run()
        fixture.cleanup.run()

        assertEquals(listOf(21, 22, 23), fixture.sessions.map { it.sessionId })
        verify(exactly = 1) { fixture.installer.abandonSession(20) }
        verify(exactly = 1) { callback.cancel() }
        listOf(21, 22, 23).forEach { id -> verify(exactly = 0) { fixture.installer.abandonSession(id) } }
        verify(exactly = 0) { fixture.scheduler.cancel(any()) }
        fixture.assertNoUpdaterActions()
    }

    @Test fun symlinkAndCleanupFailureDoNotReenableInstallationOrDeleteAnotherDirectory() {
        val fixture = Fixture(temporary.newFolder())
        val userFiles = File(fixture.files, "user").apply { mkdir() }
        val retained = File(userFiles, "user.apk").apply { writeText("keep") }
        Files.createSymbolicLink(File(fixture.files, "updates").toPath(), userFiles.toPath())
        every { fixture.context.deleteSharedPreferences("update_relaunch") } throws SecurityException("fixture")
        fixture.sessions.add(fixture.session(31))
        val pending = mockk<PendingIntent>(relaxed = true)
        fixture.callbacks[31] = pending
        every { fixture.installer.abandonSession(31) } throws SecurityException("fixture")
        val legacySettings = File(fixture.files, "datastore/update_settings.preferences_pb")
        legacySettings.parentFile!!.mkdirs()
        legacySettings.writeText("old settings")

        fixture.cleanup.run()

        assertEquals("keep", retained.readText())
        assertTrue(Files.isSymbolicLink(File(fixture.files, "updates").toPath()))
        assertFalse(legacySettings.exists())
        verify(exactly = 1) { fixture.installer.abandonSession(31) }
        verify(exactly = 0) { pending.cancel() }
        fixture.assertNoUpdaterActions()
    }

    private fun writeLegacySettings(file: File, outside: File) {
        runBlocking {
            val owner = Job()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + owner)) { file }
            try {
                store.edit {
                    it[booleanPreferencesKey("update_banner_enabled")] = true
                    it[booleanPreferencesKey("auto_install_enabled")] = true
                    it[booleanPreferencesKey("optimize_during_install")] = true
                    it[stringPreferencesKey("downloaded_apk_path")] = outside.absolutePath
                }
                assertTrue(file.isFile)
            } finally {
                owner.cancelAndJoin()
            }
        }
    }

    private class Fixture(root: File) {
        private val appPackage = "com.nuviodebug.com"
        val files = File(root, "files").apply { mkdir() }
        val relaunchMarker = File(root, "update_relaunch.xml")
        val callbacks = mutableMapOf<Int, PendingIntent>()
        val jobs = mutableMapOf<Int, JobInfo>()
        val sessions = mutableListOf<PackageInstaller.SessionInfo>()
        val scheduler = mockk<JobScheduler>(relaxed = true)
        val installer = mockk<PackageInstaller>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        val cleanup = LegacyAppUpdateCleanup(context) { callbacks[it] }

        init {
            val pm = mockk<PackageManager>()
            every { pm.packageInstaller } returns installer
            every { context.packageName } returns appPackage
            every { context.filesDir } returns files
            every { context.packageManager } returns pm
            every { context.getSystemService(JobScheduler::class.java) } returns scheduler
            every { context.deleteSharedPreferences("update_relaunch") } answers { !relaunchMarker.exists() || relaunchMarker.delete() }
            every { scheduler.getPendingJob(any()) } answers { jobs[firstArg()] }
            every { scheduler.cancel(any()) } answers { jobs.remove(firstArg()); Unit }
            every { installer.mySessions } answers { sessions.toList() }
            every { installer.abandonSession(any()) } answers { sessions.removeAll { it.sessionId == firstArg<Int>() }; Unit }
        }

        fun job(className: String): JobInfo {
            val component = mockk<ComponentName>()
            every { component.packageName } returns appPackage
            every { component.className } returns className
            return mockk { every { service } returns component }
        }

        fun session(id: Int, target: String = appPackage, installer: String = appPackage): PackageInstaller.SessionInfo =
            mockk(relaxed = true) {
                every { sessionId } returns id
                every { appPackageName } returns target
                every { installerPackageName } returns installer
            }

        fun assertNoUpdaterActions() {
            verify(exactly = 0) { scheduler.schedule(any()) }
            verify(exactly = 0) { scheduler.cancelAll() }
            verify(exactly = 0) { installer.createSession(any()) }
            verify(exactly = 0) { installer.openSession(any()) }
            verify(exactly = 0) { context.startActivity(any<Intent>()) }
        }
    }
}
