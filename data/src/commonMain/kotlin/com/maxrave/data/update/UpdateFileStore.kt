package com.maxrave.data.update

import com.maxrave.domain.data.model.update.UpdateArtifact
import okio.Buffer
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath

/**
 * App-private staging for update APKs. Temporary files are obviously distinguishable from
 * verified ones, and a previously verified APK is only replaced after the new file has passed
 * every check.
 */
internal class UpdateFileStore(
    private val fileSystem: FileSystem = FileSystem.SYSTEM,
    private val sha256Factory: () -> Sha256Digest = { platformSha256Digest() },
) {
    fun verifiedPath(
        cacheRoot: String,
        fileName: String,
    ): Path = cacheRoot.toPath() / "verified" / fileName

    /** Re-reads the file from disk: the bytes on disk, not the stream, must still match. */
    fun checkBytes(
        path: Path,
        artifact: UpdateArtifact,
    ) {
        val size = fileSystem.metadata(path).size
        if (size == null || size != artifact.sizeBytes) {
            throw UpdateDownloadException.SizeMismatch(artifact.sizeBytes, size ?: -1L)
        }
        val digest = sha256Factory()
        fileSystem.read(path) {
            val scratch = Buffer()
            while (true) {
                val read = read(scratch, 64 * 1024L)
                if (read == -1L) break
                val chunk = scratch.readByteArray(read)
                digest.update(chunk, 0, chunk.size)
            }
        }
        val actual = digest.hex()
        if (!constantTimeHexEquals(artifact.sha256, actual)) {
            throw UpdateDownloadException.ChecksumMismatch(artifact.sha256, "on-disk $actual")
        }
    }

    /** Removes a temporary file; never touches a verified destination. */
    fun discard(path: Path) {
        fileSystem.delete(path, mustExist = false)
    }

    /** Promotes a verified temporary file; a failed replacement keeps the old verified APK. */
    fun promote(
        temporary: Path,
        target: Path,
    ) {
        fileSystem.createDirectories(target.parent!!)
        if (!fileSystem.exists(target)) {
            move(temporary, target)
            return
        }
        val backup = target.parent!! / "${target.name}.previous"
        if (fileSystem.exists(backup)) fileSystem.delete(backup, mustExist = false)
        move(target, backup)
        try {
            move(temporary, target)
            fileSystem.delete(backup, mustExist = false)
        } catch (failure: Exception) {
            if (!fileSystem.exists(target) && fileSystem.exists(backup)) {
                try {
                    move(backup, target)
                } catch (_: Exception) {
                    // Best effort: the old APK is still on disk under its backup name.
                }
            }
            throw failure
        }
    }

    private fun move(
        from: Path,
        to: Path,
    ) {
        try {
            fileSystem.atomicMove(from, to)
        } catch (_: IOException) {
            fileSystem.copy(from, to)
            fileSystem.delete(from, mustExist = false)
        }
    }
}
