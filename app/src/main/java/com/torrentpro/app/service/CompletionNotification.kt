package com.torrentpro.app.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.torrentpro.app.R
import com.torrentpro.app.TorrentApplication
import com.torrentpro.app.data.model.TorrentItem
import com.torrentpro.app.ui.MainActivity

/**
 * "Download complete". Posted without the service, because a torrent whose data is already on
 * disk can finish before Android has started the service.
 */
fun showCompletionNotification(context: Context, item: TorrentItem) {
    val openApp = PendingIntent.getActivity(
        context,
        item.infoHash.hashCode(),
        Intent(context, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(context, TorrentApplication.CHANNEL_COMPLETED)
        .setSmallIcon(R.drawable.ic_stat_torrent)
        .setContentTitle("Download complete")
        .setContentText(item.name)
        .setContentIntent(openApp)
        .setAutoCancel(true)
        .build()

    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        .notify(item.infoHash.hashCode(), notification)
}
