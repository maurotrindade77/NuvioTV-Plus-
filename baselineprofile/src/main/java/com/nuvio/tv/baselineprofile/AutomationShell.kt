package com.nuvio.tv.baselineprofile

import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The shell-side UiAutomation API is available on all supported SDKs, including API 28. */
internal fun UiAutomation.readBenchmarkShell(command: String): String =
    ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand(command)).use { input ->
        val reader = Executors.newSingleThreadExecutor { task ->
            Thread(task, "NuvioBenchmarkShell").apply { isDaemon = true }
        }
        try {
            reader.submit(Callable {
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(bytes.size() + count <= 512 * 1024) { "Benchmark shell output exceeded its limit." }
                    bytes.write(buffer, 0, count)
                }
                bytes.toString(Charsets.UTF_8.name())
            }).get(16, TimeUnit.SECONDS)
        } catch (failure: TimeoutException) {
            throw IllegalStateException("Benchmark shell output timed out.", failure)
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Benchmark shell read was interrupted.", failure)
        } catch (failure: ExecutionException) {
            throw IllegalStateException("Benchmark shell output could not be read.", failure.cause)
        } finally {
            reader.shutdownNow()
        }
    }
