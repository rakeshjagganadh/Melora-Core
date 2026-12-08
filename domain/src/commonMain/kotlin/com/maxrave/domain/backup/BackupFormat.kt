package com.maxrave.domain.backup

/** Pure validation helpers shared by the Android backup/restore implementation and its tests. */
object BackupFormat {
    private const val SQLITE_HEADER = "SQLite format 3\u0000"
    private const val USER_VERSION_OFFSET = 60

    /** The first 64 bytes of a SQLite file are enough for both checks. */
    fun isSqliteHeader(bytes: ByteArray): Boolean {
        if (bytes.size < SQLITE_HEADER.length) return false
        return SQLITE_HEADER.indices.all { bytes[it] == SQLITE_HEADER[it].code.toByte() }
    }

    /** big-endian `user_version` at byte 60, or null when the header is incomplete. */
    fun userVersion(bytes: ByteArray): Int? {
        if (bytes.size < USER_VERSION_OFFSET + 4) return null
        var value = 0
        for (i in USER_VERSION_OFFSET until USER_VERSION_OFFSET + 4) {
            value = (value shl 8) or (bytes[i].toInt() and 0xFF)
        }
        return value
    }

    /**
     * Download entries are stored as `download/<relative path>`. Reject absolute paths, parent
     * traversal and Windows separators so a modified backup cannot write outside the folder.
     */
    fun safeDownloadRelativePath(entryName: String): String? {
        val prefix = "download/"
        if (!entryName.startsWith(prefix)) return null
        val relative = entryName.removePrefix(prefix)
        if (relative.isEmpty() || relative.startsWith("/") || relative.contains('\\')) return null
        val parts = relative.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return relative
    }
}
