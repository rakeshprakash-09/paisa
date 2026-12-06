package com.paisa.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Tag at payment: a new SMS entry that Paisa could not sort for sure (Other, or only a guess) gets a notification
 * with category buttons and a Note button (a text box in the notification). You know the purpose at that moment;
 * one tap teaches the learner. Write the note first: a category tap closes the notification.
 */
object Tag {
    // A channel's sound and vibration are fixed once it exists, so the vibrating one needs a new id; "tag" was v1.
    private const val CHANNEL = "tag_v2"
    private const val NOTE = "note"

    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun cancel(ctx: Context, id: Long) = nm(ctx).cancel(id.toInt())

    fun notify(ctx: Context, db: Db, id: Long) {
        val t = db.txn(id)
        // deleted, sure, or left out of totals: nothing to ask (cancel also clears a note re-post for an entry sorted meanwhile)
        if (t == null || t.skip || !(t.auto || t.category == "Other" || t.category == "Other income")) { cancel(ctx, id); return }
        val m = nm(ctx)
        m.deleteNotificationChannel("tag")
        m.createNotificationChannel(NotificationChannel(CHANNEL, "Tag new payments", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Pick a category and add a note when a bank SMS arrives"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 120)  // one short buzz
        })
        val who = t.payee.ifEmpty { "(unknown)" }
        val open = Intent(ctx, MainActivity::class.java).putExtra("edit", id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val ask = if (t.auto) "Guessed ${t.category}. Tap a category, or open to pick another." else "Tap a category, or open to pick another."
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_mono)
            .setContentTitle(money(t.amount) + (if (t.kind == "income") " from " else " to ") + who)
            .setContentText(if (t.note.isEmpty()) ask else "Note: ${t.note}. $ask")
            .setContentIntent(PendingIntent.getActivity(ctx, id.toInt(), open, flags))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)  // re-posting after a note must not buzz again
            .setCategory(Notification.CATEGORY_REMINDER)
        // Android shows at most three buttons: two categories and Note, or three categories once the note is in.
        db.suggest(t, if (t.note.isEmpty()) 2 else 3).forEachIndexed { i, c ->
            val pick = Intent(ctx, TagReceiver::class.java).putExtra("id", id).putExtra("cat", c)
            // request code per (entry, button): one shared code would make every button carry the last category
            b.addAction(Notification.Action.Builder(null, c, PendingIntent.getBroadcast(ctx, (id * 4 + i).toInt(), pick, flags)).build())
        }
        if (t.note.isEmpty()) {
            val write = Intent(ctx, TagReceiver::class.java).putExtra("id", id)
            // the system writes the typed text into this intent, so it must be mutable (explicit, to our own receiver)
            val pi = PendingIntent.getBroadcast(ctx, (id * 4 + 3).toInt(), write, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(Notification.Action.Builder(null, "Note", pi).addRemoteInput(RemoteInput.Builder(NOTE).setLabel("Note, e.g. school fees").build()).build())
        }
        m.notify(id.toInt(), b.build())
    }

    /**
     * Monthly spending limit: after a new expense, warn once when the account reaches the warning percent (Settings) of its limit,
     * and once when it reaches the limit. [prefs] remembers the level already sent for this account and month.
     */
    fun limit(ctx: Context, db: Db, id: Long) {
        val t = db.txn(id) ?: return
        if (t.kind != "expense" || t.skip || t.category == "Ignore" || t.account.isEmpty()) return
        val lim = db.limit(t.account); if (lim <= 0) return
        val ym = java.time.YearMonth.from(java.time.Instant.ofEpochMilli(t.date).atZone(java.time.ZoneId.systemDefault()))
        if (ym != java.time.YearMonth.now()) return  // an old SMS read in a later scan
        val spent = db.spentOn(t.account, ym)
        val pct = prefs(ctx).getInt("warnPct", 80)
        val level = if (spent >= lim) 2 else if (spent * 100 >= lim * pct) 1 else 0
        val key = "lim|${t.account}|$ym"
        if (level == 0 || level <= prefs(ctx).getInt(key, 0)) return
        prefs(ctx).edit().putInt(key, level).apply()
        val m = nm(ctx)
        m.createNotificationChannel(NotificationChannel("limit", "Spending limit", NotificationManager.IMPORTANCE_HIGH).apply { description = "Warns when an account nears or reaches its monthly limit" })
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        m.notify(("limit" + t.account).hashCode(), Notification.Builder(ctx, "limit").setSmallIcon(R.drawable.ic_mono).setAutoCancel(true).setContentIntent(open)
            .setContentTitle(if (level == 2) "${t.account}: limit reached" else "${t.account}: ${spent * 100 / lim}% of limit used")
            .setContentText("Spent ${money(spent)} of ${money(lim)} this month.").build())
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("paisa", Context.MODE_PRIVATE)

    /** The text typed in the Note box, or null when this intent is a category button. */
    fun noteOf(i: Intent): String? = RemoteInput.getResultsFromIntent(i)?.getCharSequence(NOTE)?.toString()?.trim()
}

/** A button on a [Tag] notification. Note: save it and show the notification again. Category: set it on that one entry, like a save in the app. */
class TagReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getLongExtra("id", -1)
        val note = Tag.noteOf(i); val cat = i.getStringExtra("cat")
        if (note == null && cat == null) return
        if (cat != null) Tag.cancel(c, id)
        val done = goAsync()  // setCategory re-checks every unsorted entry: keep it off the main thread
        Thread {
            val db = Db(c)
            try {
                if (note != null) { db.setNote(id, note); Tag.notify(c, db, id) }  // re-post ends the "sending" spinner
                else db.txn(id)?.let { db.setCategory(it, cat!!) }
            } finally { db.close(); done.finish() }
            SmsStore.onNew?.invoke()
        }.start()
    }
}
