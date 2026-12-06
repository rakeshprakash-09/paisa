package com.paisa.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.YearMonth
import java.time.ZoneId

data class Txn(val id: Long, val kind: String, val amount: Long, val date: Long, val payee: String, val category: String, val skip: Boolean = false, val auto: Boolean = false, val account: String = "", val note: String = "")
/** A payee with entries still in Other (or only guessed), for the review screen. */
data class Grp(val payee: String, val kind: String, val n: Int, val sum: Long, val id: Long, val guess: String, val date: Long = 0)
data class Slice(val id: Long, val name: String, val amount: Long)

/** Amounts in paise, dates in epoch millis. Ignored entries (card bills, own accounts) are kept but left out of every total. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "paisa_lite.db", null, 12) {

    /** The built-in list is only a seed: every category is a row in `cat`, so every one of them can be renamed or removed. A name you deleted stays out. */
    private fun seed(db: SQLiteDatabase) {
        val gone = HashSet<String>()
        db.rawQuery("SELECT kind,old FROM cat_alias", null).use { c -> while (c.moveToNext()) gone.add(c.getString(0) + "|" + c.getString(1)) }
        EXPENSE_CATS.forEach { if ("expense|$it" !in gone) db.execSQL("INSERT OR IGNORE INTO cat(kind,name) VALUES('expense',?)", arrayOf<Any>(it)) }
        INCOME_CATS.forEach { if ("income|$it" !in gone) db.execSQL("INSERT OR IGNORE INTO cat(kind,name) VALUES('income',?)", arrayOf<Any>(it)) }
    }

    override fun onCreate(db: SQLiteDatabase) {
        // sig = one SMS; UNIQUE makes every scan and live receive safe to repeat
        db.execSQL("CREATE TABLE txn(id INTEGER PRIMARY KEY AUTOINCREMENT, sig TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, amount INTEGER NOT NULL, date INTEGER NOT NULL, payee TEXT NOT NULL, category TEXT NOT NULL, skip INTEGER NOT NULL DEFAULT 0, auto INTEGER NOT NULL DEFAULT 0, edited INTEGER NOT NULL DEFAULT 0, account TEXT NOT NULL DEFAULT '', taught INTEGER NOT NULL DEFAULT 0, note TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE acct(name TEXT PRIMARY KEY, opening INTEGER NOT NULL DEFAULT 0, type TEXT NOT NULL DEFAULT '', lim INTEGER NOT NULL DEFAULT 0)")  // opening balance, in paise, on the SMS start date
        db.execSQL("CREATE TABLE skip_pat(pat TEXT PRIMARY KEY)")
        db.execSQL("CREATE INDEX ix_txn_date ON txn(date)")
        db.execSQL("CREATE TABLE rule(payee TEXT NOT NULL, kind TEXT NOT NULL, category TEXT NOT NULL, PRIMARY KEY(payee, kind))")
        db.execSQL("CREATE TABLE cat(kind TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(kind, name))")
        db.execSQL("CREATE TABLE cat_alias(kind TEXT NOT NULL, old TEXT NOT NULL, new TEXT NOT NULL, PRIMARY KEY(kind, old))")
        db.execSQL("CREATE TABLE acct_alias(key TEXT PRIMARY KEY, name TEXT NOT NULL)")  // acctKey -> the account name an SMS label goes to
        seed(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {
        if (o < 3) { db.execSQL("ALTER TABLE txn ADD skip INTEGER NOT NULL DEFAULT 0"); db.execSQL("CREATE TABLE skip_pat(pat TEXT PRIMARY KEY)") }
        if (o < 4) db.execSQL("ALTER TABLE txn ADD auto INTEGER NOT NULL DEFAULT 0")  // 1 = category guessed by Bayes, not by a rule or you
        if (o < 2) db.execSQL("CREATE TABLE cat(kind TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(kind, name))")
        if (o < 5) db.execSQL("CREATE TABLE cat_alias(kind TEXT NOT NULL, old TEXT NOT NULL, new TEXT NOT NULL, PRIMARY KEY(kind, old))")
        if (o < 7) {  // v7: "Transfer" is now "Ignore"; `edited` marks entries you changed by hand (a rescan leaves them alone)
            db.execSQL("ALTER TABLE txn ADD edited INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE OR IGNORE cat SET name='Ignore' WHERE name='Transfer'")
            db.execSQL("DELETE FROM cat WHERE name='Transfer'")
            db.execSQL("UPDATE txn SET category='Ignore' WHERE category='Transfer'")
            db.execSQL("UPDATE rule SET category='Ignore' WHERE category='Transfer'")
            db.execSQL("UPDATE cat_alias SET new='Ignore' WHERE new='Transfer'")
        }
        if (o < 8) {  // v8: which account or card an entry came from, and the balance each account started with
            db.execSQL("ALTER TABLE txn ADD account TEXT NOT NULL DEFAULT ''")
            db.execSQL("CREATE TABLE acct(name TEXT PRIMARY KEY, opening INTEGER NOT NULL DEFAULT 0)")
        }
        if (o < 9) {  // v9: `taught` marks entries whose category you chose; the learner trains on them, one example each
            db.execSQL("ALTER TABLE txn ADD taught INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE txn SET taught=1 WHERE category NOT IN ('Other','Other income') AND (edited=1 OR sig LIKE 'manual|%')")
        }
        if (o < 10) db.execSQL("ALTER TABLE txn ADD note TEXT NOT NULL DEFAULT ''")  // v10: your own note, apart from the payee
        if (o < 12) {  // v12: account type, and a monthly spending limit in paise (0 = none). Placed before v11: its merge() writes these columns
            db.execSQL("ALTER TABLE acct ADD type TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE acct ADD lim INTEGER NOT NULL DEFAULT 0")
        }
        if (o < 11) {  // v11: one account per acctKey; the most used label names it, the other wordings merge into it
            db.execSQL("CREATE TABLE acct_alias(key TEXT PRIMARY KEY, name TEXT NOT NULL)")
            val names = ArrayList<String>()
            db.rawQuery("SELECT name FROM (SELECT account AS name, COUNT(*) AS n FROM txn WHERE account<>'' GROUP BY account UNION ALL SELECT name, 0 FROM acct) GROUP BY name ORDER BY SUM(n) DESC", null).use { c -> while (c.moveToNext()) names.add(c.getString(0)) }
            names.forEach { val to = canon(db, it); if (to != it) merge(db, it, to) }
        }
        if (o < 6) reorder(db)  // v5: the built-ins become rows, in front of yours. v6: a rename that moved its row to the end goes back in place
    }

    /** Rebuild `cat` with the seeded names in front, in their own order, then your own rows in theirs. */
    private fun reorder(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE cat RENAME TO cat_old")
        db.execSQL("CREATE TABLE cat(kind TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(kind, name))")
        seed(db)
        db.execSQL("INSERT OR IGNORE INTO cat(kind,name) SELECT kind,name FROM cat_old ORDER BY rowid")
        db.execSQL("DROP TABLE cat_old")
    }

    /** Every category, in the order they are shown: the seeded ones first, then the ones you added. */
    fun cats(kind: String): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT name FROM cat WHERE kind=? ORDER BY rowid", arrayOf(kind)).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    fun addCat(kind: String, name: String) {
        val w = writableDatabase
        w.execSQL("INSERT OR IGNORE INTO cat(kind,name) VALUES(?,?)", arrayOf<Any>(kind, name))
        live(w, kind, name)
    }

    /** A name that is a live category needs no mapping: an old alias for it would hide the new name from the parser. */
    private fun live(w: SQLiteDatabase, kind: String, name: String) { w.execSQL("DELETE FROM cat_alias WHERE kind=? AND old=?", arrayOf<Any>(kind, name)) }

    /** Entries on this category, so you know what a delete moves. */
    fun catCount(kind: String, name: String): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM txn WHERE kind=? AND category=?", arrayOf(kind, name)).use { if (it.moveToNext()) it.getInt(0) else 0 }

    /** Rename a category: its entries and the payee rules that point at it follow, and parser guesses of the old name land on the new one. */
    @Synchronized fun renameCat(kind: String, from: String, to: String) {
        if (from == to || from in FIXED_CATS || to in FIXED_CATS) return  // a reserved name would move the entries out of the totals
        val w = writableDatabase
        w.execSQL("UPDATE OR IGNORE cat SET name=? WHERE kind=? AND name=?", arrayOf<Any>(to, kind, from))  // in place, so the list order holds; ignored when [to] exists
        w.execSQL("DELETE FROM cat WHERE kind=? AND name=?", arrayOf<Any>(kind, from))
        w.execSQL("UPDATE txn SET category=? WHERE kind=? AND category=?", arrayOf<Any>(to, kind, from))
        w.execSQL("UPDATE rule SET category=? WHERE kind=? AND category=?", arrayOf<Any>(to, kind, from))
        w.execSQL("UPDATE cat_alias SET new=? WHERE kind=? AND new=?", arrayOf<Any>(to, kind, from))  // keep older renames pointing at the live name
        w.execSQL("INSERT OR REPLACE INTO cat_alias(kind,old,new) VALUES(?,?,?)", arrayOf<Any>(kind, from, to))
        live(w, kind, to)
        forget()
    }

    /** Delete a category; its entries and rules fall back to Other, so no money leaves the totals. */
    @Synchronized fun delCat(kind: String, name: String) {
        if (name in FIXED_CATS) return
        val other = if (kind == "income") "Other income" else "Other"
        val w = writableDatabase
        w.execSQL("DELETE FROM cat WHERE kind=? AND name=?", arrayOf<Any>(kind, name))
        w.execSQL("UPDATE txn SET category=?, taught=0 WHERE kind=? AND category=?", arrayOf<Any>(other, kind, name))
        w.execSQL("UPDATE rule SET category=? WHERE kind=? AND category=?", arrayOf<Any>(other, kind, name))
        w.execSQL("UPDATE cat_alias SET new=? WHERE kind=? AND new=?", arrayOf<Any>(other, kind, name))
        w.execSQL("INSERT OR REPLACE INTO cat_alias(kind,old,new) VALUES(?,?,?)", arrayOf<Any>(kind, name, other))
        forget()
    }

    private fun range(ym: YearMonth): Array<String> {
        val z = ZoneId.systemDefault()
        fun ms(m: YearMonth) = m.atDay(1).atStartOfDay(z).toInstant().toEpochMilli().toString()
        return arrayOf(ms(ym), ms(ym.plusMonths(1)))
    }

    private val others = FIXED_CATS - "Ignore"
    private val models = HashMap<String, Bayes>()
    private val memories = HashMap<String, Memory>()
    private val rules = HashMap<String, List<Pair<String, String>>>()  // kind -> (payee, category), newest first
    private val aliases = HashMap<String, Map<String, String>>()  // kind -> old name -> live name
    private fun forget() { models.clear(); memories.clear(); rules.clear(); aliases.clear() }

    /** The parser still guesses the names a category had before you renamed or deleted it; land them on the live name. */
    private fun mapped(kind: String, name: String): String {
        var n = name
        repeat(4) {  // a rename chain, and a stop for a cycle
            val m = aliases.getOrPut(kind) {
                val h = HashMap<String, String>()
                readableDatabase.rawQuery("SELECT old,new FROM cat_alias WHERE kind=?", arrayOf(kind)).use { c -> while (c.moveToNext()) h[c.getString(0)] = c.getString(1) }
                h
            }
            n = m[n] ?: return n
        }
        return n
    }

    /** One Bayes model per kind, trained from entries whose category came from a keyword rule or from you (never from an earlier guess). */
    private fun model(kind: String): Bayes = models.getOrPut(kind) {
        val m = Bayes()
        readableDatabase.rawQuery("SELECT payee,category FROM txn WHERE kind=? AND payee<>'' AND auto=0 AND category NOT IN ('Other','Other income') GROUP BY lower(payee),category", arrayOf(kind)).use { c ->
            while (c.moveToNext()) m.train(c.getString(0), c.getString(1))
        }
        // what you set by hand counts three times
        readableDatabase.rawQuery("SELECT payee,category FROM rule WHERE kind=?", arrayOf(kind)).use { c ->
            while (c.moveToNext()) m.train(c.getString(0), c.getString(1), 3)
        }
        m
    }

    private fun predict(kind: String, payee: String): String? = if (payee.isBlank()) null else model(kind).predict(payee)

    /** Every entry you sorted yourself, one example each (not one per payee: the same payee can mean two categories). */
    private fun memory(kind: String): Memory = memories.getOrPut(kind) {
        val ex = ArrayList<Ex>()
        readableDatabase.rawQuery("SELECT payee,amount,date,account,category FROM txn WHERE kind=? AND taught=1 AND payee<>'' AND category NOT IN ('Other','Other income')", arrayOf(kind)).use { c ->
            while (c.moveToNext()) ex.add(Ex(c.getString(0), c.getLong(1), c.getLong(2), c.getString(3), c.getString(4)))
        }
        Memory(ex)
    }

    /**
     * Category and auto flag for an entry you did not sort: your sorted entries of this payee ([Memory]), then a saved
     * payee rule, then the keyword guess [g], then Bayes. See [combine].
     */
    private fun decide(kind: String, x: Ex, g: String): Pair<String, Int> {
        val m = memory(kind).guess(x)
        return combine(m, if (m == null) rule(x.payee, kind) else null, g, others, if (kind == "income") "Other income" else "Other") { predict(kind, x.payee) }
    }

    /** Payee rule: kept as a fallback for payees whose sorted entries were purged. A gateway or bank name gets none. */
    private fun learn(payee: String, kind: String, cat: String) {
        if (payee.isBlank() || GENERIC.containsMatchIn(payee)) return
        writableDatabase.execSQL("REPLACE INTO rule(payee,kind,category) VALUES(?,?,?)", arrayOf<Any>(payee.lowercase(), kind, cat))
        forget()
    }

    /**
     * The new entry's id, or -1 when this SMS is already stored. [fixed]: you picked [guess]; the entry becomes an example and the
     * entries Paisa sorted are re-checked. Otherwise [decide] picks the category.
     */
    @Synchronized fun add(sig: String, kind: String, amount: Long, date: Long, payee: String, guess: String, fixed: Boolean = false, account: String = "", note: String = ""): Long {
        val g = mapped(kind, guess)
        val (cat, auto) = if (fixed) g to 0 else decide(kind, Ex(payee, amount, date, account), g)
        val v = ContentValues().apply {
            put("sig", sig); put("kind", kind); put("amount", amount); put("date", date); put("payee", payee); put("category", cat); put("auto", auto); put("account", account)
            put("taught", if (fixed) 1 else 0); put("note", note)
            put("skip", if (skipMatch(patterns(), skipText(payee, sig))) 1 else 0)
        }
        val id = writableDatabase.insertWithOnConflict("txn", null, v, SQLiteDatabase.CONFLICT_IGNORE)
        if (id != -1L && fixed) { learn(payee, kind, g); relearn() }
        return id
    }

    fun setNote(id: Long, note: String) { writableDatabase.execSQL("UPDATE txn SET note=? WHERE id=?", arrayOf<Any>(note, id)) }

    /** Up to [n] live categories to offer for [t]: Paisa's guess, then what you gave this payee (newest first), then your most used. */
    fun suggest(t: Txn, n: Int = 3): List<String> {
        val live = cats(t.kind).toSet()
        val out = LinkedHashSet<String>()
        if (t.auto) out.add(t.category)
        if (t.payee.isNotBlank()) readableDatabase.rawQuery("SELECT payee,category FROM txn WHERE kind=? AND taught=1 ORDER BY date DESC", arrayOf(t.kind)).use { c ->
            while (c.moveToNext()) if (samePayee(c.getString(0), t.payee)) out.add(c.getString(1))
        }
        readableDatabase.rawQuery("SELECT category FROM txn WHERE kind=? GROUP BY category ORDER BY COUNT(*) DESC", arrayOf(t.kind)).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        out.addAll(live)  // a new install has no history yet
        return out.filter { it in live && it !in FIXED_CATS }.take(n)
    }

    /** Text the patterns are tried on: payee + SMS body (sig is "sender|day|body"; manual entries have no body). */
    private fun skipText(payee: String, sig: String) = payee + "\n" + (sig.split("|", limit = 3).getOrNull(2)?.takeUnless { sig.startsWith("manual|") } ?: "")

    /** Stored entries from this SMS text: the plain [base] sig and its "#n" copies. */
    fun sigCount(base: String): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM txn WHERE sig=?1 OR substr(sig,1,length(?1)+1)=?1||'#'", arrayOf(base)).use { if (it.moveToNext()) it.getInt(0) else 0 }

    fun patterns(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT pat FROM skip_pat ORDER BY rowid", null).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    fun addPattern(p: String) { writableDatabase.execSQL("INSERT OR IGNORE INTO skip_pat(pat) VALUES(?)", arrayOf<Any>(p)); reskip() }
    fun delPattern(p: String) { writableDatabase.execSQL("DELETE FROM skip_pat WHERE pat=?", arrayOf<Any>(p)); reskip() }

    /** Re-evaluate every entry against the current patterns. ponytail: full table pass; fine for thousands of rows. */
    private fun reskip() {
        val pats = patterns(); val w = writableDatabase
        w.beginTransaction()
        try {
            w.rawQuery("SELECT id,payee,sig FROM txn", null).use { c ->
                while (c.moveToNext()) w.execSQL("UPDATE txn SET skip=? WHERE id=?", arrayOf<Any>(if (skipMatch(pats, skipText(c.getString(1), c.getString(2)))) 1 else 0, c.getLong(0)))
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
    }

    /** Your saved category for this payee (or a longer/shorter spelling of it), newest rule first. */
    private fun rule(payee: String, kind: String): String? {
        if (payee.isBlank()) return null
        val all = rules.getOrPut(kind) {
            ArrayList<Pair<String, String>>().also { out ->
                readableDatabase.rawQuery("SELECT payee,category FROM rule WHERE kind=? ORDER BY rowid DESC", arrayOf(kind)).use { c -> while (c.moveToNext()) out.add(c.getString(0) to c.getString(1)) }
            }
        }
        return all.firstOrNull { samePayee(it.first, payee) }?.second
    }

    fun month(ym: YearMonth): List<Txn> {
        val out = ArrayList<Txn>()
        readableDatabase.rawQuery("SELECT id,kind,amount,date,payee,category,skip,auto,account,note FROM txn WHERE date>=? AND date<? ORDER BY date DESC", range(ym)).use { c ->
            while (c.moveToNext()) out.add(Txn(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4), c.getString(5), c.getInt(6) == 1, c.getInt(7) == 1, c.getString(8), c.getString(9)))
        }
        return out
    }

    /** All months: payee, note, category or whole-rupee amount contains [q]. ponytail: LIKE scan, fine for a personal ledger. */
    fun search(q: String): List<Txn> {
        val out = ArrayList<Txn>()
        val l = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        readableDatabase.rawQuery("SELECT id,kind,amount,date,payee,category,skip,auto,account,note FROM txn WHERE payee LIKE ?1 ESCAPE '\\' OR note LIKE ?1 ESCAPE '\\' OR category LIKE ?1 ESCAPE '\\' OR account LIKE ?1 ESCAPE '\\' OR CAST(amount/100 AS TEXT) LIKE ?1 ESCAPE '\\' ORDER BY date DESC LIMIT 300", arrayOf(l)).use { c ->
            while (c.moveToNext()) out.add(Txn(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4), c.getString(5), c.getInt(6) == 1, c.getInt(7) == 1, c.getString(8), c.getString(9)))
        }
        return out
    }

    /**
     * You chose [cat] for this one entry. It becomes an example (it is never changed for you again), and every
     * entry Paisa sorted is re-checked against your examples. Your other choices stay as they are.
     * Returns (1, entries the re-check moved out of Other).
     */
    @Synchronized fun setCategory(t: Txn, cat: String): Pair<Int, Int> {
        writableDatabase.execSQL("UPDATE txn SET category=?, auto=0, taught=1 WHERE id=?", arrayOf<Any>(cat, t.id))
        learn(t.payee, t.kind, cat)
        forget()
        return 1 to relearn()
    }

    /** Keyword guess for a stored entry, from its payee (which you may have edited) and its SMS text. */
    private fun keywordGuess(kind: String, payee: String, sig: String): String =
        mapped(kind, categorize(kind, payee, if (sig.startsWith("manual|")) "" else sig.split("|", limit = 3).getOrNull(2) ?: ""))

    /**
     * Re-decide every entry you did not sort yourself, from your examples, rules, keywords and Bayes.
     * shortcut: a full pass of every such entry against your examples; fine for a few thousand, move it off the UI thread if saves lag.
     * Returns entries moved out of Other.
     */
    @Synchronized fun relearn(): Int {
        forget()
        val w = writableDatabase
        class Row(val id: Long, val sig: String, val kind: String, val amount: Long, val date: Long, val payee: String, val cat: String, val auto: Int, val account: String)
        val rows = ArrayList<Row>()
        w.rawQuery("SELECT id,sig,kind,amount,date,payee,category,auto,account FROM txn WHERE taught=0", null).use { c ->
            while (c.moveToNext()) rows.add(Row(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4), c.getString(5), c.getString(6), c.getInt(7), c.getString(8)))
        }
        var moved = 0
        w.beginTransaction()
        try {
            for (r in rows) {
                val (cat, auto) = decide(r.kind, Ex(r.payee, r.amount, r.date, r.account), keywordGuess(r.kind, r.payee, r.sig))
                if (cat == r.cat && auto == r.auto) continue
                w.execSQL("UPDATE txn SET category=?, auto=? WHERE id=?", arrayOf<Any>(cat, auto, r.id))
                if (r.cat in others && cat !in others) moved++
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        return moved
    }

    /**
     * Run the current parser over every stored SMS again (after a parser change). Fixes payee, direction and
     * category unless you set the category yourself; drops entries the parser now rejects (reminders, OTPs).
     * Returns (changed, removed).
     */
    @Synchronized fun reparse(): Pair<Int, Int> {
        val w = writableDatabase
        class Row(val id: Long, val sig: String, val kind: String, val payee: String, val cat: String, val auto: Int, val edited: Int, val taught: Int, val amount: Long, val date: Long)
        val rows = ArrayList<Row>()
        w.rawQuery("SELECT id,sig,kind,payee,category,auto,edited,taught,amount,date FROM txn WHERE sig NOT LIKE 'manual|%'", null).use { c ->
            while (c.moveToNext()) rows.add(Row(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5), c.getInt(6), c.getInt(7), c.getLong(8), c.getLong(9)))
        }
        val pats = patterns(); var changed = 0; var removed = 0
        forget()
        w.beginTransaction()
        try {
            for (r in rows) {
                if (r.edited == 1) {  // you changed this entry: keep it as it is; only the skip patterns still apply
                    w.execSQL("UPDATE txn SET skip=? WHERE id=?", arrayOf<Any>(if (skipMatch(pats, skipText(r.payee, r.sig))) 1 else 0, r.id)); continue
                }
                val p = r.sig.split("|", limit = 3)
                val s = if (p.size == 3) parseSms(p[0], p[2]) else null
                if (s == null) { w.delete("txn", "id=?", arrayOf(r.id.toString())); removed++; continue }
                val acc = canon(w, accountOf(p[0], p[2]))
                w.execSQL("UPDATE txn SET account=? WHERE id=?", arrayOf<Any>(acc, r.id))  // not counted as "changed": it only fills the account in
                val ruleCat = rule(s.payee, s.kind)
                if (ruleCat == null && r.payee.isNotBlank() && s.payee != r.payee) rule(r.payee, r.kind)?.let { w.execSQL("INSERT OR IGNORE INTO rule(payee,kind,category) VALUES(?,?,?)", arrayOf<Any>(s.payee.lowercase(), s.kind, it)) }
                val keep = r.taught == 1 && s.kind == r.kind  // your choice stands unless the parser now reads the other direction
                val (cat, auto) = if (keep) r.cat to 0 else decide(s.kind, Ex(s.payee, r.amount, r.date, acc), mapped(s.kind, s.category))
                if (s.payee == r.payee && s.kind == r.kind && cat == r.cat && auto == r.auto) continue
                w.execSQL("UPDATE txn SET kind=?, payee=?, category=?, auto=?, taught=?, skip=? WHERE id=?",
                    arrayOf<Any>(s.kind, s.payee, cat, auto, if (keep) 1 else 0, if (skipMatch(pats, skipText(s.payee, r.sig))) 1 else 0, r.id))
                changed++
            }
            w.setTransactionSuccessful()
        } finally { w.endTransaction() }
        return changed to removed
    }

    /** Entries still in Other, or whose category is only a guess, newest first. One row each, not grouped. */
    fun reviewGroups(): List<Grp> {
        val out = ArrayList<Grp>()
        readableDatabase.rawQuery(
            "SELECT payee,kind,1,amount,id,CASE WHEN auto=1 THEN category ELSE '' END,date FROM txn " +
                "WHERE (category IN ('Other','Other income') OR auto=1) AND payee<>'' AND skip=0 ORDER BY date DESC LIMIT 300", null
        ).use { c -> while (c.moveToNext()) out.add(Grp(c.getString(0), c.getString(1), c.getInt(2), c.getLong(3), c.getLong(4), c.getString(5), c.getLong(6))) }
        return out
    }

    fun txn(id: Long): Txn? =
        readableDatabase.rawQuery("SELECT id,kind,amount,date,payee,category,skip,auto,account,note FROM txn WHERE id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) Txn(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4), c.getString(5), c.getInt(6) == 1, c.getInt(7) == 1, c.getString(8), c.getString(9)) else null
        }

    @Synchronized fun update(t: Txn) {
        val v = ContentValues().apply { put("kind", t.kind); put("amount", t.amount); put("date", t.date); put("payee", t.payee); put("category", t.category); put("auto", 0); put("edited", 1); put("note", t.note); if (t.category !in others) put("taught", 1); put("account", t.account) }
        forget()
        writableDatabase.update("txn", v, "id=?", arrayOf(t.id.toString()))
    }

    /** (sender, text) of the SMS behind an entry; null for manual ones. Read back from sig = "sender|day|text". */
    fun sms(id: Long): Pair<String, String>? {
        readableDatabase.rawQuery("SELECT sig FROM txn WHERE id=?", arrayOf(id.toString())).use { c ->
            if (!c.moveToFirst() || c.getString(0).startsWith("manual|")) return null
            val p = c.getString(0).split("|", limit = 3)
            return if (p.size == 3) p[0] to p[2] else null
        }
    }

    /** Remove every SMS entry dated before [ms]. Entries you added by hand, rules and your categories stay. Returns entries removed. */
    @Synchronized fun purgeBefore(ms: Long): Int = writableDatabase.delete("txn", "date<? AND sig NOT LIKE 'manual|%'", arrayOf(ms.toString())).also { if (it > 0) forget() }

    fun delete(id: Long) { writableDatabase.delete("txn", "id=?", arrayOf(id.toString())) }

    /** Highest entry id; ids only grow (AUTOINCREMENT), so entries above a saved value are new since then. */
    fun maxId(): Long = readableDatabase.rawQuery("SELECT IFNULL(MAX(id),0) FROM txn", null).use { it.moveToFirst(); it.getLong(0) }

    // ---- accounts and balances ----

    /** Every account or card: the ones the SMS named, the ones you added, and the ones you gave an opening balance. */
    fun accounts(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT name FROM (SELECT account AS name FROM txn WHERE account<>'' UNION SELECT name FROM acct) ORDER BY lower(name)", null).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    /** Add an account with no entries yet (a manual one such as "Cash"). */
    fun addAccount(name: String) { writableDatabase.execSQL("INSERT OR IGNORE INTO acct(name,opening) VALUES(?,0)", arrayOf<Any>(name)) }

    fun opening(name: String): Long =
        readableDatabase.rawQuery("SELECT opening FROM acct WHERE name=?", arrayOf(name)).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    /** What this account held on the SMS start date; every later balance carries on from it. */
    fun setOpening(name: String, paise: Long) = setCol(name, "opening", paise)

    /** Account kind: Savings, Credit card, ... ("" = not set). */
    fun type(name: String): String = readableDatabase.rawQuery("SELECT type FROM acct WHERE name=?", arrayOf(name)).use { if (it.moveToFirst()) it.getString(0) else "" }
    fun setType(name: String, type: String) = setCol(name, "type", type)

    /** Monthly spending limit in paise; 0 = none. */
    fun limit(name: String): Long = readableDatabase.rawQuery("SELECT lim FROM acct WHERE name=?", arrayOf(name)).use { if (it.moveToFirst()) it.getLong(0) else 0L }
    fun setLimit(name: String, paise: Long) = setCol(name, "lim", paise)

    // [col] is always a literal from this file; the row is created first so a column write never wipes the others
    private fun setCol(name: String, col: String, v: Any) {
        val w = writableDatabase
        w.execSQL("INSERT OR IGNORE INTO acct(name,opening) VALUES(?,0)", arrayOf<Any>(name))
        w.execSQL("UPDATE acct SET $col=? WHERE name=?", arrayOf(v, name))
    }

    /** Spend on [name] in [ym]: expenses only; card bills and own-account moves (Ignore) are left out. */
    fun spentOn(name: String, ym: YearMonth): Long =
        readableDatabase.rawQuery("SELECT COALESCE(SUM(amount),0) FROM txn WHERE kind='expense' AND category<>'Ignore' AND skip=0 AND account=? AND date>=? AND date<?", arrayOf(name) + range(ym)).use { it.moveToFirst(); it.getLong(0) }

    /** Rename an account on every entry; the opening balance moves with it (summed when [to] already exists). New SMS for [from] go to [to] too. */
    @Synchronized fun renameAccount(from: String, to: String) {
        if (from == to) return
        val w = writableDatabase
        merge(w, from, to)
        w.execSQL("UPDATE acct_alias SET name=? WHERE name=?", arrayOf<Any>(to, from))  // older merges follow the new name
        w.execSQL("INSERT OR REPLACE INTO acct_alias(key,name) VALUES(?,?)", arrayOf<Any>(acctKey(from), to))
    }

    /** Move every entry and the opening balance of [from] onto [to]. */
    private fun merge(db: SQLiteDatabase, from: String, to: String) {
        db.execSQL("INSERT OR IGNORE INTO acct(name,opening) VALUES(?,0)", arrayOf<Any>(to))
        db.execSQL("UPDATE acct SET opening=opening+(SELECT COALESCE(SUM(opening),0) FROM acct WHERE name=?) WHERE name=?", arrayOf<Any>(from, to))
        // type and limit: keep the target's own, else take the merged account's
        db.execSQL("UPDATE acct SET type=COALESCE((SELECT type FROM acct WHERE name=?),'') WHERE name=? AND type=''", arrayOf<Any>(from, to))
        db.execSQL("UPDATE acct SET lim=COALESCE((SELECT lim FROM acct WHERE name=?),0) WHERE name=? AND lim=0", arrayOf<Any>(from, to))
        db.execSQL("DELETE FROM acct WHERE name=?", arrayOf<Any>(from))
        db.execSQL("UPDATE txn SET account=? WHERE account=?", arrayOf<Any>(to, from))
    }

    /** The account an SMS label goes to: the name already saved for its acctKey, else the label itself (saved for next time). */
    @Synchronized fun accountName(label: String): String = canon(writableDatabase, label)

    private fun canon(db: SQLiteDatabase, label: String): String {
        if (label.isEmpty()) return ""
        val k = acctKey(label)
        db.rawQuery("SELECT name FROM acct_alias WHERE key=?", arrayOf(k)).use { if (it.moveToFirst()) return it.getString(0) }
        db.execSQL("INSERT INTO acct_alias(key,name) VALUES(?,?)", arrayOf<Any>(k, label))
        return label
    }

    /**
     * Balance of every account at the moment [ym] begins: its opening balance plus every entry dated before it, all months.
     * Money moved to your own account or a card bill (Ignore) counts here: it leaves one account and lands in another.
     * Entries on no account are grouped under "". Only entries a skip pattern left out stay out.
     */
    fun balances(before: YearMonth): Map<String, Long> {
        val ms = range(before)[0]
        val out = LinkedHashMap<String, Long>()
        readableDatabase.rawQuery("SELECT name,opening FROM acct", null).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getLong(1) }
        readableDatabase.rawQuery("SELECT account,SUM(CASE WHEN kind='income' THEN amount ELSE -amount END) FROM txn WHERE skip=0 AND date<? GROUP BY account", arrayOf(ms)).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = (out[c.getString(0)] ?: 0L) + c.getLong(1)
        }
        return out
    }

    /** Net money that moved in [ym] between your own accounts or to card bills (the Ignore entries): in the balance, not in income or spend. */
    fun ignoredNet(ym: YearMonth): Long =
        readableDatabase.rawQuery("SELECT SUM(CASE WHEN kind='income' THEN amount ELSE -amount END) FROM txn WHERE category='Ignore' AND skip=0 AND date>=? AND date<?", range(ym)).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    /** (income, spend) for the month, ignored entries excluded. */
    fun totals(ym: YearMonth): Pair<Long, Long> {
        var i = 0L; var e = 0L
        readableDatabase.rawQuery("SELECT kind,SUM(amount) FROM txn WHERE category<>'Ignore' AND skip=0 AND date>=? AND date<? GROUP BY kind", range(ym)).use { c ->
            while (c.moveToNext()) if (c.getString(0) == "income") i = c.getLong(1) else e = c.getLong(1)
        }
        return i to e
    }

    /** Biggest category first. Slice.id is the category's index in its list, so colours stay stable. */
    fun byCategory(kind: String, ym: YearMonth): List<Slice> {
        val names = cats(kind)
        val out = ArrayList<Slice>()
        readableDatabase.rawQuery("SELECT category,SUM(amount) FROM txn WHERE kind=? AND category<>'Ignore' AND skip=0 AND date>=? AND date<? GROUP BY category ORDER BY 2 DESC", arrayOf(kind) + range(ym)).use { c ->
            while (c.moveToNext()) out.add(Slice(T.catIdxOf(kind, c.getString(0), names).toLong(), c.getString(0), c.getLong(1)))
        }
        return out
    }

    fun topPayees(kind: String, ym: YearMonth, n: Int): List<Slice> {
        val out = ArrayList<Slice>()
        readableDatabase.rawQuery("SELECT payee,SUM(amount) FROM txn WHERE kind=? AND category<>'Ignore' AND skip=0 AND payee<>'' AND date>=? AND date<? GROUP BY lower(payee) ORDER BY 2 DESC LIMIT $n", arrayOf(kind) + range(ym)).use { c ->
            while (c.moveToNext()) out.add(Slice(out.size.toLong(), c.getString(0), c.getLong(1)))
        }
        return out
    }
}
