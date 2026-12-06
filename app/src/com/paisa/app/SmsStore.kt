package com.paisa.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony

/** The one place an SMS becomes a stored entry. Returns true when something new was added. */
object SmsStore {
    /** Nothing dated before this is kept or read (local midnight of the day chosen in Settings; default 30 Oct 2026). */
    @Volatile var from: Long = dayMs(DEFAULT_DAY)

    private const val DEFAULT_DAY = 20_756L  // 2026-10-30 as epoch day

    fun dayMs(epochDay: Long): Long = java.time.LocalDate.ofEpochDay(epochDay).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun day(ctx: Context): Long = ctx.getSharedPreferences("paisa", Context.MODE_PRIVATE).getLong("fromDay", DEFAULT_DAY)
    fun setDay(ctx: Context, epochDay: Long) { ctx.getSharedPreferences("paisa", Context.MODE_PRIVATE).edit().putLong("fromDay", epochDay).apply(); from = dayMs(epochDay) }

    /** Read the saved start date into [from]; the SMS receiver can run before any screen does. */
    fun load(ctx: Context) { from = dayMs(day(ctx)) }

    /** Set by the visible screen so a live SMS refreshes it. */
    @Volatile var onNew: (() -> Unit)? = null

    /** True while an inbox scan runs, so a second one does not start. */
    @Volatile var scanning = false

    /** [seen] counts identical SMS inside one inbox scan; a live SMS (null) counts the copies already stored. Returns the new entry's id, or -1. */
    fun add(db: Db, address: String, body: String, ms: Long, seen: MutableMap<String, Int>? = null): Long {
        if (ms < from) return -1
        val s = parseSms(address, body) ?: return -1
        // The first copy keeps the plain sig; a repeat of the same text on one day gets "#1", "#2"...
        // shortcut: if the live receiver missed the 2nd copy and a later scan starts after the 1st, the 2nd is lost; add the inbox _id then.
        val base = "$address|${Math.floorDiv(ms, 86_400_000L)}|$body"
        val n = if (seen != null) (seen[base] ?: 0).also { seen[base] = it + 1 } else db.sigCount(base)
        val sig = if (n == 0) base else "$base#$n"
        return db.add(sig, s.kind, s.amount, ms, s.payee, s.category, account = db.accountName(accountOf(address, body)))
    }

    /** Read the inbox from [since]; returns entries added. */
    fun scan(ctx: Context, db: Db, since: Long): Int {
        var n = 0
        val seen = HashMap<String, Int>()
        val w = db.writableDatabase
        // same lock as Db's own methods, taken before the transaction: the UI thread then waits here, never inside SQLite while holding it
        synchronized(db) {
        w.beginTransaction()
        try {
            ctx.contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("address", "date", "body"),
                "date>=?", arrayOf(maxOf(since, from).toString()), "date ASC")?.use { c ->
                while (c.moveToNext()) if (add(db, c.getString(0) ?: continue, c.getString(2) ?: continue, c.getLong(1), seen) != -1L) n++
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        }
        return n
    }
}

/** Live pickup: every new SMS is parsed the moment it arrives. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        SmsStore.load(c)
        val m = Telephony.Sms.Intents.getMessagesFromIntent(i)?.takeIf { it.isNotEmpty() } ?: return
        val db = Db(c)
        val id = try {
            SmsStore.add(db, m[0].originatingAddress ?: return, m.joinToString("") { it.messageBody ?: "" }, System.currentTimeMillis())
                .also { if (it != -1L) { runCatching { Tag.notify(c, db, it) }; runCatching { Tag.limit(c, db, it) } } }  // a notification failure must not lose the entry
        } finally { db.close() }
        if (id != -1L) SmsStore.onNew?.invoke()
    }
}
