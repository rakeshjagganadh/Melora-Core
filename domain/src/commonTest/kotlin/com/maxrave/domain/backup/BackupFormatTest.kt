package com.maxrave.domain.backup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupFormatTest {
    private fun sqlite(version: Int): ByteArray {
        val bytes = ByteArray(64)
        "SQLite format 3\u0000".forEachIndexed { i, c -> bytes[i] = c.code.toByte() }
        bytes[60] = (version ushr 24).toByte()
        bytes[61] = (version ushr 16).toByte()
        bytes[62] = (version ushr 8).toByte()
        bytes[63] = version.toByte()
        return bytes
    }

    @Test
    fun reads_sqlite_header_and_user_version() {
        val bytes = sqlite(27)
        assertTrue(BackupFormat.isSqliteHeader(bytes))
        assertEquals(27, BackupFormat.userVersion(bytes))
        assertFalse(BackupFormat.isSqliteHeader(ByteArray(64)))
        assertNull(BackupFormat.userVersion(ByteArray(8)))
    }

    @Test
    fun rejects_unsafe_download_paths() {
        assertEquals("a/b.opus", BackupFormat.safeDownloadRelativePath("download/a/b.opus"))
        assertNull(BackupFormat.safeDownloadRelativePath("download/../secret"))
        assertNull(BackupFormat.safeDownloadRelativePath("download//file"))
        assertNull(BackupFormat.safeDownloadRelativePath("download/C:\\secret"))
        assertNull(BackupFormat.safeDownloadRelativePath("other/file"))
    }
}
