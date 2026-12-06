package com.paisa.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.LocalDateTime
import java.time.ZoneId

/** "Review your expenses" reminder. Settings in prefs: remFreq, remMin, remDow, remDom (see [Remind]). */
object Reminder {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("paisa", Context.MODE_PRIVATE)
    private fun intent(ctx: Context) = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Set the next alarm, or cancel it when the reminder is off. Call after a settings change, after a reminder, and after boot. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = prefs(ctx); val f = p.getInt("remFreq", Remind.OFF)
        if (f == Remind.OFF) { am.cancel(intent(ctx)); return }
        val at = Remind.next(LocalDateTime.now(), f, p.getInt("remMin", 20 * 60), p.getInt("remDow", 7), p.getInt("remDom", 1))
        // shortcut: inexact alarm (no exact-alarm permission), so Android may delay it by some minutes; upgrade only if that matters.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent(ctx))
    }

    fun notify(ctx: Context) {
        val m = ctx.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("review", "Review reminder", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Reminds you to review your expenses" })
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        m.notify(7, Notification.Builder(ctx, "review").setSmallIcon(R.drawable.ic_mono).setAutoCancel(true).setContentIntent(open)
            .setContentTitle("Review your expenses").setContentText("Check and sort your recent spends.").build())
    }
}

/** Fires at the reminder time and again after a reboot (alarms do not survive one). */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) runCatching { Reminder.notify(c) }  // a notification failure must not stop the next alarm
        Reminder.schedule(c)
    }
}
