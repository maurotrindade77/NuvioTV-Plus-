package com.nuvio.tv.baselineprofile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkEnvironmentTest {
    private val daily = "com.nuviodebug.com"
    private val benchmark = "com.nuvioplus.tv.tclp755.debug"

    @Test fun explicitTargetWinsOverExpectedVariantAndUsesActiveUser() {
        val device = Device()
        device.run(explicit = benchmark, expected = daily) { target ->
            assertEquals(benchmark, target)
            assertEquals("en-US", device.property)
            assertEquals("en-US", device.setting)
        }
        assertEquals(listOf(benchmark), device.activated)
        assertTrue("pm list packages --user 10 $benchmark" in device.commands)
        assertEquals("es-ES", device.property)
        assertEquals("pt-BR,en-GB", device.setting)
    }

    @Test fun missingExactPackageDoesNotActivateAnotherInstalledCopy() {
        val device = Device(installed = listOf(daily, "$benchmark.alternative"))
        val error = reject(device, explicit = benchmark)
        assertTrue(error.message!!.contains("not installed"))
    }

    @Test fun unavailableInventoryFailsPriorToAnyWrite() {
        val error = reject(Device(inventoryUnavailable = true), explicit = benchmark)
        assertTrue(error.message!!.contains("Cannot verify"))
    }

    @Test fun malformedInventoryFailsPriorToAnyWrite() {
        val device = Device().apply { inventoryText = "Error: user unavailable" }
        val error = reject(device, explicit = benchmark)
        assertTrue(error.message!!.contains("inventory was unavailable"))
    }

    @Test fun runnerAndInvalidExplicitArgumentsFailWithoutFallback() {
        for (value in listOf(TEST_MODULE_PACKAGE, "", "com.nuvio.tv;invalid")) {
            val device = Device()
            val error = reject(device, explicit = value)
            assertTrue(error.message!!.contains("Invalid benchmark target"))
            assertEquals(emptyList<String>(), device.commands)
        }
    }

    @Test fun ambiguousSelectionAndContextConflictFailWithoutFallback() {
        assertTrue(reject(Device(), explicit = null, expected = null).message!!.contains("unspecified"))
        assertTrue(reject(Device(), explicit = benchmark, context = daily).message!!.contains("conflicts"))
        assertTrue(reject(Device(), explicit = null, context = daily).message!!.contains("conflicts"))
    }

    @Test fun knownVariantIsExactWhenContextIsSelfInstrumenting() {
        val device = Device()
        device.run(explicit = null) { assertEquals(benchmark, it) }
        assertEquals(listOf(benchmark), device.activated)
    }

    @Test fun emptyPropertyAndAbsentSettingAreRestoredIndependently() {
        val device = Device(property = "", setting = null)
        device.run(explicit = benchmark) { assertEquals("en-US", device.setting) }
        assertEquals("", device.property)
        assertEquals(null, device.setting)
        assertTrue("setprop persist.sys.locale ''" in device.writes)
        assertTrue("settings --user 10 delete system system_locales" in device.writes)
    }

    @Test fun absentPropertyCannotBeRecreatedDuringPreflight() {
        val missing = Device(property = null)
        assertTrue(reject(missing, explicit = benchmark).message!!.contains("absent property"))
    }

    @Test fun preflightPermissionFailureNeverSwitchesTheLocale() {
        val device = Device()
        device.fail = { it.startsWith("setprop ") }
        assertThrows(IllegalStateException::class.java) { device.run(explicit = benchmark) {} }
        assertTrue(device.activated.isEmpty())
        assertFalse(device.writes.any { "en-US" in it })
        assertEquals("pt-BR,en-GB", device.setting)
    }

    @Test fun partialMutationRestoresBothOriginals() {
        val device = Device()
        device.fail = { it == "settings --user 10 put system system_locales 'en-US'" }
        assertThrows(IllegalStateException::class.java) { device.run(explicit = benchmark) {} }
        assertTrue(device.activated.isEmpty())
        assertTrue("setprop persist.sys.locale 'en-US'" in device.writes)
        assertEquals("es-ES", device.property)
        assertEquals("pt-BR,en-GB", device.setting)
    }

    @Test fun journeyErrorIsKeptAndBothSettingsAreRestored() {
        val device = Device()
        val failure = IllegalArgumentException("fixture journey")
        assertSame(failure, assertThrows(IllegalArgumentException::class.java) {
            device.run(explicit = benchmark) { throw failure }
        })
        assertEquals("es-ES", device.property)
        assertEquals("pt-BR,en-GB", device.setting)
    }

    @Test fun cleanupFailureDoesNotMaskJourneyOrPreventSecondRestore() {
        val device = Device()
        val primary = IllegalArgumentException("fixture journey")
        assertSame(primary, assertThrows(IllegalArgumentException::class.java) {
            device.run(explicit = benchmark) {
                device.fail = { it == "setprop persist.sys.locale 'es-ES'" }
                throw primary
            }
        })
        assertEquals("en-US", device.property)
        assertEquals("pt-BR,en-GB", device.setting)
        assertTrue(primary.suppressed.single().message!!.contains("could not be fully restored"))
        assertEquals(2, primary.suppressed.single().suppressed.size)
    }

    @Test fun cleanupFailureAloneFailsTheRun() {
        val device = Device()
        val failure = assertThrows(IllegalStateException::class.java) {
            device.run(explicit = benchmark) { device.fail = { "system_locales 'pt-BR,en-GB'" in it } }
        }
        assertEquals("es-ES", device.property)
        assertTrue(failure.message!!.contains("could not be fully restored"))
    }

    @Test fun alreadyEnglishDoesNotWriteAnyLocale() {
        val device = Device(property = "en-US", setting = "en-US")
        device.run(explicit = benchmark) {}
        assertEquals(emptyList<String>(), device.writes)
        assertEquals(listOf(benchmark), device.activated)
    }

    @Test fun androidCommandShapeExecutesWithoutPreParsingTheShellString() {
        assertEquals("fixture\n", checkedBenchmarkShell(::runtimeExec, "printf 'fixture\\n'"))
    }

    @Test fun androidCommandPreservesEmptyOutput() {
        assertEquals("", checkedBenchmarkShell(::runtimeExec, ":"))
    }

    @Test fun androidCommandPreservesQuotedAndEmptyArguments() {
        assertEquals("[two words][]", checkedBenchmarkShell(::runtimeExec, "printf '[%s][%s]' 'two words' ''"))
    }

    @Test fun androidCommandReportsRealNonZeroExit() {
        val failure = assertThrows(IllegalStateException::class.java) { checkedBenchmarkShell(::runtimeExec, "false") }
        assertTrue(failure.message!!.contains("command failed"))
    }

    @Test fun earlyShellExitCannotSatisfyTheExitMarker() {
        val failure = assertThrows(IllegalStateException::class.java) { checkedBenchmarkShell(::runtimeExec, "printf 'partial'; exit 0") }
        assertTrue(failure.message!!.contains("Cannot read benchmark shell exit status"))
    }

    private fun runtimeExec(command: String): String {
        val process = Runtime.getRuntime().exec(command)
        try {
            return process.inputStream.bufferedReader().use { it.readText() }
        } finally {
            process.destroyForcibly()
        }
    }

    private fun reject(device: Device, explicit: String?, context: String = TEST_MODULE_PACKAGE, expected: String? = benchmark): IllegalStateException {
        val error = assertThrows(IllegalStateException::class.java) {
            device.run(explicit, context, expected) { error("Unexpected activation of $it") }
        }
        assertEquals(emptyList<String>(), device.activated)
        assertEquals(emptyList<String>(), device.writes)
        return error
    }

    private inner class Device(
        var property: String? = "es-ES", var setting: String? = "pt-BR,en-GB",
        val installed: List<String> = listOf(daily, benchmark), val inventoryUnavailable: Boolean = false,
    ) {
        val commands = mutableListOf<String>()
        val writes = mutableListOf<String>()
        val activated = mutableListOf<String>()
        var fail: (String) -> Boolean = { false }
        var inventoryText: String? = null

        fun run(explicit: String?, context: String = TEST_MODULE_PACKAGE, expected: String? = benchmark, block: (String) -> Unit) {
            BenchmarkEnvironment(::shell).run(explicit, context, TEST_MODULE_PACKAGE, expected) {
                activated += it
                block(it)
            }
        }

        private fun shell(command: String): String {
            commands += command
            if (command == "am get-current-user") return "10\n"
            if (command.startsWith("pm list packages --user 10 ")) {
                check(!inventoryUnavailable)
                return inventoryText ?: installed.joinToString("\n") { "package:$it" }
            }
            if (command == "getprop") return property?.let { "[persist.sys.locale]: [$it]\n" }.orEmpty()
            if (command == "settings --user 10 list system") return setting?.let { "system_locales=$it\n" }.orEmpty()
            writes += command
            check(!fail(command)) { "fixture command failed" }
            when {
                command.startsWith("setprop persist.sys.locale '") -> property = command.substringAfter('\'').substringBeforeLast('\'')
                command.startsWith("settings --user 10 put system system_locales '") -> setting = command.substringAfter('\'').substringBeforeLast('\'')
                command == "settings --user 10 delete system system_locales" -> setting = null
                else -> error("Unexpected command $command")
            }
            return ""
        }
    }
}
