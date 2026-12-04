package com.nuvio.tv.baselineprofile

import java.util.Base64

private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")
private val userPattern = Regex("0|[1-9][0-9]*")
private val localePattern = Regex("[A-Za-z0-9_.,#-]*")
private val exitMarker = Regex("\\n__NUVIO_SHELL_STATUS__=([0-9]+)\\s*$")
private const val ENGLISH_LOCALE = "en-US"
internal const val TEST_MODULE_PACKAGE = "com.nuvio.tv.baselineprofile"
internal const val TARGET_PACKAGE_ARGUMENT = "androidx.benchmark.targetPackageName"

/** UiAutomation's server tokenizes the command with Runtime.exec(String). */
internal fun checkedBenchmarkShell(execute: (String) -> String, command: String): String {
    val script = "exec 2>&1\n$command\n__nuvio_status=\$?\nprintf '\\n__NUVIO_SHELL_STATUS__=%s\\n' \"\$__nuvio_status\"\n"
    val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_8))
    // The entire argument to sh -c is a single token. The inner script is recovered on
    // stdin, where quotes and empty arguments are parsed without Runtime.exec splitting them.
    val output = execute("sh -c printf\${IFS}%s\${IFS}'$encoded'|base64\${IFS}-d|timeout\${IFS}-k\${IFS}2\${IFS}12\${IFS}sh")
    val status = checkNotNull(exitMarker.find(output)) { "Cannot read benchmark shell exit status." }
    check(status.groupValues[1] == "0") { "Benchmark shell command failed: ${command.substringBefore(' ')}" }
    return output.substring(0, status.range.first)
}

internal class BenchmarkEnvironment(
    private val shell: (String) -> String,
    private val log: (String) -> Unit = {},
) {
    fun run(
        explicit: String?, context: String?, runnerPackage: String, expected: String?, block: (String) -> Unit,
    ) {
        val usableContext = context?.takeUnless { it == runnerPackage || it == TEST_MODULE_PACKAGE }
        val target = explicit ?: usableContext ?: expected ?: error("Benchmark target is unspecified. Supply $TARGET_PACKAGE_ARGUMENT.")
        check(target.matches(packagePattern) && target != runnerPackage && target != TEST_MODULE_PACKAGE) {
            "Invalid benchmark target. Supply the app package in $TARGET_PACKAGE_ARGUMENT."
        }
        check(usableContext == null || (usableContext == target && (explicit != null || expected == null || target == expected))) {
            "Benchmark target conflicts with the instrumentation context."
        }

        val user = currentUser()
        val inventory = try {
            shell("pm list packages --user $user $target").lineSequence().filter { it.isNotBlank() }.toList()
        } catch (failure: Exception) {
            throw IllegalStateException("Cannot verify the installed benchmark target for user $user.", failure)
        }
        check(inventory.all { it.startsWith("package:") && it.removePrefix("package:").matches(packagePattern) }) {
            "Android package inventory was unavailable for user $user."
        }
        check("package:$target" in inventory) { "Benchmark target $target is not installed for user $user." }
        log("Benchmark target $target verified for user $user")
        withEnglishLocale(user) { block(target) }
    }

    private fun currentUser(): String = shell("am get-current-user").trim().also {
        check(it.matches(userPattern)) { "Cannot identify the active Android user for the benchmark." }
    }

    private data class LocaleSnapshot(val property: String, val setting: String?)

    private fun readLocale(user: String): LocaleSnapshot {
        val properties = shell("getprop").lineSequence().filter { it.startsWith("[persist.sys.locale]:") }.toList()
        val property = properties.singleOrNull()?.let { Regex("^\\[persist\\.sys\\.locale]: \\[(.*)]$").matchEntire(it) }
            ?.groupValues?.get(1) ?: error("Cannot capture persist.sys.locale. An absent property cannot be restored by setprop.")
        val settings = shell("settings --user $user list system")
        val entry = Regex("[A-Za-z0-9_.-]+=.*")
        check(settings.lineSequence().filter { it.isNotBlank() }.all(entry::matches)) { "Cannot read system settings for user $user." }
        val locales = settings.lineSequence().filter { it.startsWith("system_locales=") }.toList()
        check(locales.size <= 1) { "Cannot uniquely capture system_locales for user $user." }
        val setting = locales.singleOrNull()?.substringAfter('=')
        check(property.matches(localePattern) && (setting == null || setting.matches(localePattern))) {
            "Cannot restore the original Android locale values safely."
        }
        return LocaleSnapshot(property, setting)
    }

    private fun writeProperty(value: String) = shell("setprop persist.sys.locale '$value'")

    private fun writeSetting(user: String, value: String?) = if (value == null) {
        shell("settings --user $user delete system system_locales")
    } else {
        shell("settings --user $user put system system_locales '$value'")
    }

    private fun withEnglishLocale(user: String, block: () -> Unit) {
        check(currentUser() == user) { "Active Android user changed after target validation." }
        val original = readLocale(user)
        val english = LocaleSnapshot(ENGLISH_LOCALE, ENGLISH_LOCALE)
        if (original == english) {
            log("Benchmark locale already verified as $ENGLISH_LOCALE for user $user")
            block()
            return
        }
        log("Locale recovery for user $user: persist.sys.locale='${original.property}', " +
            "system_locales=${original.setting?.let { "'$it'" } ?: "<absent>"}")
        var primary: Throwable? = null
        try {
            // Check write access with the original values before making a locale change.
            writeProperty(original.property)
            writeSetting(user, original.setting)
            check(readLocale(user) == original && currentUser() == user) { "Locale preflight failed for user $user." }

            if (original.property != english.property) writeProperty(english.property)
            if (original.setting != english.setting) writeSetting(user, english.setting)
            check(readLocale(user) == english && currentUser() == user) { "Could not set the benchmark locale for user $user." }
            block()
        } catch (failure: Throwable) {
            primary = failure
            throw failure
        } finally {
            val failures = mutableListOf<Throwable>()
            fun restore(description: String, action: () -> Unit) {
                try {
                    action()
                } catch (failure: Throwable) {
                    failures += IllegalStateException("Locale restoration failed: $description (user $user).", failure)
                }
            }
            restore("persist.sys.locale") { writeProperty(original.property) }
            restore("system_locales") { writeSetting(user, original.setting) }
            restore("verification") {
                check(readLocale(user) == original) { "Locale state differs from the recorded snapshot." }
            }
            if (failures.isNotEmpty()) {
                val cleanup = IllegalStateException("Benchmark locale could not be fully restored for user $user.")
                failures.forEach(cleanup::addSuppressed)
                log(checkNotNull(cleanup.message))
                if (primary != null) primary.addSuppressed(cleanup) else throw cleanup
            }
        }
    }
}
