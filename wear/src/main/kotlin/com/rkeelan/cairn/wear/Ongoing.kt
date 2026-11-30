package com.rkeelan.cairn.wear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status

/**
 * Keeps Cairn on screen while shopping. Wear OS hides an app and shows the watch face a while after the screen dims, unless the app has an
 * Ongoing Activity: a notification that the system keeps the app in front for, and that puts Cairn's icon on the watch face to come back to.
 * The notification goes after [HOLD_MILLIS] with nothing ticked, since each tick posts it again.
 *
 * Google documents Ongoing Activity for Wear OS 6 and earlier, and offers Live Update for Wear OS 7 and later. Should Cairn drop back to the
 * watch face on a newer watch, a Live Update is the likely fix.
 */
object Ongoing {
    /** Shows that [toBuy] items are left, and keeps Cairn on screen for another [HOLD_MILLIS]. Does nothing without leave to post notifications. */
    fun show(context: Context, toBuy: Int) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.channel_shopping), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = context.resources.getQuantityString(R.plurals.to_buy, toBuy, toBuy)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_status)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(HOLD_MILLIS)
        OngoingActivity.Builder(context, NOTIFICATION, notification)
            .setStaticIcon(R.drawable.ic_status)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(text).build())
            .build()
            .apply(context)
        manager.notify(NOTIFICATION, notification.build())
    }

    /** Lets the watch face come back when the screen dims. */
    fun end(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION)
    }

    /** How long Cairn stays on screen after it opens or an item is ticked. */
    const val HOLD_MILLIS = 30 * 60 * 1000L

    private const val CHANNEL = "shopping"
    private const val NOTIFICATION = 1
}
