package com.maxrave.media3.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.maxrave.common.MEDIA_NOTIFICATION
import com.maxrave.logger.Logger

/**
 * Android never rewrites the displayed name of an existing notification channel, and the legacy
 * channel ID itself carried the old product name. On an upgraded installation we therefore create
 * a new, MELORA-named channel and copy the user's existing settings into it.
 *
 * The old channel is deliberately left in place: deleting it would discard the user's choices and
 * is not required for playback. Once every active client uses the new ID, the old one is simply
 * unused. A fresh installation never sees the legacy channel at all.
 */
internal object PlaybackNotificationChannelMigration {
    private const val LEGACY_CHANNEL_ID = "SimpMusic Playback Notification ID"
    private const val TAG = "PlaybackChannel"

    fun migrate(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val legacy = manager.getNotificationChannel(LEGACY_CHANNEL_ID) ?: return
        if (manager.getNotificationChannel(MEDIA_NOTIFICATION.NOTIFICATION_CHANNEL_ID) != null) return

        runCatching { manager.createNotificationChannel(copyOf(legacy, context)) }
            .onFailure { Logger.w(TAG, "Could not migrate playback channel: ${it.message}") }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun copyOf(
        legacy: NotificationChannel,
        context: Context,
    ): NotificationChannel {
        val channel =
            NotificationChannel(
                MEDIA_NOTIFICATION.NOTIFICATION_CHANNEL_ID,
                context.getString(com.maxrave.media3.R.string.notification_channel_name),
                legacy.importance,
            )
        channel.description = legacy.description
        channel.lockscreenVisibility = legacy.lockscreenVisibility
        channel.enableVibration(legacy.shouldVibrate())
        channel.vibrationPattern = legacy.vibrationPattern
        channel.setShowBadge(legacy.canShowBadge())
        if (legacy.sound != null) {
            channel.setSound(legacy.sound, legacy.audioAttributes)
        } else {
            channel.setSound(null, null)
        }
        runCatching { channel.setBypassDnd(legacy.canBypassDnd()) }
            .onFailure { Logger.w(TAG, "Could not copy bypass-DND setting: ${it.message}") }
        return channel
    }
}
