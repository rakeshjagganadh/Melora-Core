package com.maxrave.domain.data.model.update

/** Real byte counts reported by the streaming downloader, never a fabricated percentage. */
data class DownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
)
