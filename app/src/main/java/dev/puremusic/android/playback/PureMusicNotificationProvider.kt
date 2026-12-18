package dev.puremusic.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import dev.puremusic.android.R

/**
 * Media3 media notification with the PureMusic vinyl-mark status-bar icon and
 * a dedicated playback channel. The default Media3 provider would otherwise use
 * its generic play icon, which is why the app logo was missing in the system
 * media controls / notification shade.
 */
@OptIn(UnstableApi::class)
class PureMusicNotificationProvider(context: Context) : DefaultMediaNotificationProvider(
    context,
    { DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID },
    CHANNEL_ID,
    R.string.notification_channel_name,
) {
    init {
        setSmallIcon(R.drawable.ic_stat_puremusic)
    }

    companion object {
        const val CHANNEL_ID = "puremusic_playback"
    }
}
