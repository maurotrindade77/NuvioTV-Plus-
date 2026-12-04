package com.nuvio.tv.ui.screens.collection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CollectionTransferFilesTest {
    @Test fun tclExportsUseADirectorySeparateFromKnownInstallations() {
        val candidate = "com.nuvioplus.tv.tclp755"
        assertEquals("Download/NuvioTV Plus TCL/", collectionExportPath(candidate))
        for (legacy in listOf("com.nuvio.tv", "com.nuviodebug.com", "com.nuvio.tv.debug")) {
            assertNotEquals(collectionExportPath(candidate), collectionExportPath(legacy))
        }
        assertNotEquals(collectionExportPath(candidate), collectionExportPath("$candidate.debug"))
        assertEquals(listOf(collectionExportPath(candidate), "Download/"), collectionImportPaths(candidate))
    }
}
