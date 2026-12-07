package com.paisa.app

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.SharedPreferences
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Bump when the SMS parser changes: the next scan re-reads the whole inbox and re-parses stored entries. */
private const val PV = 5

/** Three destinations: Transactions (the month's entries, by day), Accounts (balance of each) and Analyse (where the money goes). */
class MainActivity : Activity() {
    private lateinit var db: Db
    private lateinit var prefs: SharedPreferences
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var roll: LinearLayout  // body plus the torn edge: what the paper feed moves
    private lateinit var nav: LinearLayout
    private lateinit var fab: View
    private var ym = YearMonth.now()
    private var tab = 0
    private var kind = "expense"
    private var q = ""  // search text; search bar shown while q is non-null
    private var searching = false
    private lateinit var searchBar: android.widget.EditText
    private lateinit var months: View
    private var review = false  // "Sort payees" screen instead of the tabs
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
    private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val headFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
    private val perms = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
    private val notifPerm = if (android.os.Build.VERSION.SDK_INT >= 33) arrayOf("android.permission.POST_NOTIFICATIONS") else emptyArray()  // the tag-at-payment notification
    private var scanned = false
    private val zone get() = ZoneId.systemDefault()
    private var animNow = false  // true while render(anim = true) builds the rows: new entries then print in
    private var seen = 0L  // entries with a higher id are new since the last visit and keep their mark

    override fun onCreate(b: Bundle?) {
        prefs = getSharedPreferences("paisa", MODE_PRIVATE)
        T.mode = prefs.getInt("theme", 0)
        T.dark = when (T.mode) { 1 -> false; 2 -> true; else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES }
        setTheme(if (T.dark) R.style.AppDark else R.style.AppLight)
        super.onCreate(b)
        Fonts.init(assets)
        Reminder.schedule(this)  // keeps the alarm right after an app update
        SmsStore.load(this)
        db = Db(this)
        if (!prefs.contains("seen")) prefs.edit().putLong("seen", db.maxId()).apply()
        seen = prefs.getLong("seen", 0)
        setContentView(shell().also { if (b == null && ValueAnimator.areAnimatorsEnabled()) splash(it as FrameLayout) })
        if (smsOk()) { scanned = true; scan() }
        (perms + notifPerm).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }.let { if (it.isNotEmpty()) requestPermissions(it.toTypedArray(), 1) }
        openFromNotification(intent)
    }

    private fun smsOk() = perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (smsOk() && !scanned) { scanned = true; scan() } else render()  // notifications are optional: the SMS grant alone decides the scan
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); openFromNotification(i) }

    /** A tap on a tag-at-payment notification opens that entry's edit dialog, with its SMS. */
    private fun openFromNotification(i: Intent?) {
        val id = i?.getLongExtra("edit", -1L) ?: -1L
        if (id <= 0) return
        i?.removeExtra("edit")  // a rotation re-delivers the intent; open the dialog once
        db.txn(id)?.let { addEntry(it) }
    }

    override fun onResume() {
        super.onResume(); seen = prefs.getLong("seen", seen); render(false)  // the receiver may have added entries while we were away
        SmsStore.onNew = { runOnUiThread { if (!isFinishing && !isDestroyed) render(false) } }
    }

    override fun onPause() {
        super.onPause(); SmsStore.onNew = null
        prefs.edit().putLong("seen", db.maxId()).apply()  // seen on screen once: the next visit drops the mark
    }

    private fun scanOrAsk() { if (perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) scan(true) else requestPermissions(perms, 1) }

    /** Read the inbox off the main thread. First run, or a parser change (PV), goes back one year; later runs read only SMS newer than the last scan, so an entry you deleted stays deleted. */
    private fun scan(manual: Boolean = false) {
        if (SmsStore.scanning) { if (manual) Toast.makeText(this, "Scan already running", Toast.LENGTH_SHORT).show(); return }
        SmsStore.scanning = true
        val start = System.currentTimeMillis()
        val full = prefs.getInt("pv", 0) < PV || SmsStore.from < prefs.getLong("scanfrom", SmsStore.from)  // parser changed, or the start date moved earlier
        val since = if (full) SmsStore.from else prefs.getLong("last", start - 365L * 86_400_000L)
        Thread {
            var fixed = 0; var purged = 0
            val n = runCatching {
                purged = db.purgeBefore(SmsStore.from)
                val added = SmsStore.scan(this, db, since)
                if (full) fixed = db.reparse().let { it.first + it.second }
                db.relearn()
                added
            }
            SmsStore.scanning = false
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                n.onSuccess {
                    prefs.edit().putLong("last", start).putInt("pv", PV).putLong("scanfrom", SmsStore.from).apply()
                    if (it > 0 || fixed > 0 || purged > 0) Toast.makeText(this, "$it new from SMS" + (if (fixed > 0) " · $fixed re-read" else "") + (if (purged > 0) " · $purged old removed" else ""), Toast.LENGTH_SHORT).show()
                }.onFailure { alert("SMS scan failed", it.message ?: it.toString()) }
                render(false)
            }
        }.start()
    }

    override fun onBackPressed() { if (searching) { endSearch(); render() } else if (review) { review = false; render() } else super.onBackPressed() }

    private val monthLabel by lazy { tv("", 14f, T.ink(), true).apply { letterSpacing = 0.16f; setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER } }
    private val monthSub by lazy { tv("", 11f, T.sub()).apply { letterSpacing = 0.06f; setSingleLine(); gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) } }

    private fun shell(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(6), dp(6), dp(6)) }
        bar.addView(icon(R.drawable.ic_mark, T.chromeInk(), 26).apply { imageTintList = null })
        bar.addView(hspace(10))
        bar.addView(tv("paisa", 20f, T.chromeInk(), true).apply { letterSpacing = 0.04f }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(iconButton(R.drawable.ic_search, "Search entries", T.chromeInk()) { toggleSearch() })
        bar.addView(iconButton(R.drawable.ic_repeat, "Scan SMS now", T.chromeInk()) { scanOrAsk() })
        bar.addView(iconButton(R.drawable.ic_settings, "Settings", T.chromeInk()) { settings() })
        col.addView(bar)
        searchBar = input("Search payee, category or amount").apply {
            visibility = View.GONE; setSingleLine(); setPadding(dp(14), dp(10), dp(14), dp(10)); typeface = Fonts.body
            background = android.graphics.drawable.GradientDrawable().apply { setColor(T.surface()); setStroke(dp(2), T.ink()) }
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(e: android.text.Editable?) { q = e.toString().trim(); render(false) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        col.addView(searchBar, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(18), 0, dp(18), dp(8)) })
        // the printer slot; the paper comes out from under it
        col.addView(View(this).apply { background = rrect(T.slot(), 7); elevation = dp(2).toFloat() }, LinearLayout.LayoutParams(-1, dp(14)).apply { setMargins(dp(12), 0, dp(12), 0) })
        val paper = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val months = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(T.surface()); setPadding(dp(4), dp(10), dp(4), 0) }
        months.addView(iconButton(R.drawable.ic_prev, "Previous month", T.ink()) { endSearch(); ym = ym.minusMonths(1); render() })
        months.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(monthLabel); addView(monthSub)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        months.addView(iconButton(R.drawable.ic_next, "Next month", T.ink()) { endSearch(); ym = ym.plusMonths(1); render() })
        paper.addView(months); this.months = months
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(T.surface()); setPadding(dp(18), dp(4), dp(18), dp(16)) }
        roll = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(body); addView(ZigzagView(this@MainActivity))
            addView(vspace(88))  // room for the add button over the last line
        }
        scroll = ScrollView(this).apply { addView(roll); isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        paper.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        fab = FrameLayout(this).apply {
            background = ripple(rrect(T.fab(), 28), 28)
            isClickable = true; elevation = dp(6).toFloat()
            contentDescription = "Add entry"
            addView(icon(R.drawable.ic_add, T.onFab(), 26), FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            setOnClickListener { addEntry() }
        }
        // distance is measured from the turning point, so a finger that slips back a few px does not flip the button:
        // 4 dp down from the highest point hides it, 48 dp up from the lowest point (or the top) shows it
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            if (fabOn) { mark = minOf(mark, y); if (y - mark > dp(4)) showFab(false) }
            else { mark = maxOf(mark, y); if (mark - y >= dp(48) || y == 0) showFab(true) }
        }
        col.addView(FrameLayout(this).apply {
            addView(paper, FrameLayout.LayoutParams(-1, -1).apply { setMargins(dp(18), -dp(7), dp(18), 0) })
            addView(fab, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(20), dp(20)) })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        nav = LinearLayout(this).apply { setBackgroundColor(T.navBg()) }
        col.addView(nav)

        return FrameLayout(this).apply {
            setBackgroundColor(T.bg())
            addView(col, FrameLayout.LayoutParams(-1, -1))
        }
    }

    private var fabOn = true
    private var mark = 0  // turning point: the top-most scroll position while the button shows, the bottom-most while hidden

    private fun showFab(on: Boolean) {
        if (on == fabOn) return  // one animation per change, so a jitter cannot restart it
        fabOn = on; mark = scroll.scrollY
        fab.animate().translationY(if (on) 0f else dp(96).toFloat()).setDuration(150).start()
    }

    private fun buildNav() {
        nav.removeAllViews()
        listOf("Transactions" to R.drawable.ic_records, "Accounts" to R.drawable.ic_c_cash, "Analyse" to R.drawable.ic_stats).forEachIndexed { i, (label, ic) ->
            val on = i == tab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(12), 0, dp(14)); isClickable = true
                contentDescription = label + if (on) ", selected" else ""
                setOnClickListener { if (tab != i || searching) { endSearch(); tab = i; render() } }
            }
            val pill = FrameLayout(this).apply {
                background = rrect(if (on) T.primary() else android.graphics.Color.TRANSPARENT, 16)
                addView(icon(ic, if (on) T.onPrimary() else T.chromeSub(), 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
            }
            item.addView(pill, LinearLayout.LayoutParams(dp(60), dp(32)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            item.addView(tv(label.uppercase(Locale.ENGLISH), 10f, if (on) T.chromeInk() else T.chromeSub(), true).apply { letterSpacing = 0.06f; setSingleLine(); setPadding(0, dp(4), 0, 0) }, LinearLayout.LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL })
            nav.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** [anim] false on a plain refresh (resume, scan done) so data does not replay its entrance. */
    private fun toggleSearch() {
        if (searching) { endSearch(); render(); return }
        searching = true
        searchBar.visibility = View.VISIBLE
        searchBar.requestFocus(); getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(searchBar, 0)
        render()
    }

    /** Leave search mode. While it is on, render() shows only search results, so every other control must call this first. */
    private fun endSearch() {
        if (!searching) return
        searching = false
        searchBar.visibility = View.GONE
        searchBar.setText("")  // watcher clears q
        q = ""
        searchBar.clearFocus()
        getSystemService(android.view.inputmethod.InputMethodManager::class.java).hideSoftInputFromWindow(searchBar.windowToken, 0)
    }

    private fun render(anim: Boolean = true) {
        if (!::body.isInitialized) return
        months.visibility = if (searching) View.GONE else View.VISIBLE
        fab.visibility = if (!searching && !review && tab == 0) View.VISIBLE else View.GONE
        if (searching) { body.removeAllViews(); searchResults(); return }
        monthLabel.text = (if (review) "Sort payees" else ym.format(monthFmt)).uppercase(Locale.ENGLISH)  // the nav already names the tab
        // the sub line says how fresh the roll is: the last SMS read for this month, else the month's end
        monthSub.text = (if (ym == YearMonth.now()) "read " + Instant.ofEpochMilli(prefs.getLong("last", System.currentTimeMillis())).atZone(zone).format(DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH))
            else "closed " + ym.atEndOfMonth().format(dayFmt)).uppercase(Locale.ENGLISH)
        buildNav()
        body.removeAllViews()
        animNow = anim && android.animation.ValueAnimator.areAnimatorsEnabled()
        if (review) review() else when (tab) { 0 -> records(); 1 -> accounts(); else -> analyse() }
        if (anim) { scroll.scrollTo(0, 0); showFab(true); feed(roll) }
        animNow = false
    }

    private fun pct(a: Long, t: Long) = (a * 100 / t).let { if (it == 0L) "<1%" else "$it%" }

    private fun dayHead(d: LocalDate): View {
        val today = LocalDate.now()
        val name = when (d) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> d.format(headFmt) }
        return tv("-- ${name.uppercase(Locale.ENGLISH)} --", 13f, T.sub()).apply { gravity = Gravity.CENTER; setPadding(0, dp(16), 0, dp(4)) }
    }

    private fun searchResults() {
        val list = if (q.isEmpty()) emptyList() else db.search(q)
        if (list.isEmpty()) body.addView(tv(if (q.isEmpty()) "Type to search all months." else "No entries match \"$q\".", 14f, T.sub()).apply { setPadding(dp(4), dp(20), 0, 0) })
        else dayRows(list)
    }

    private fun dayRows(list: List<Txn>) {
        var printed = 0
        list.groupBy { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }.forEach { (d, rows) ->
            body.addView(dayHead(d))
            rows.forEach { t ->
                val inc = t.kind == "income"
                val muted = t.category == "Ignore" || t.skip
                val time = Instant.ofEpochMilli(t.date).atZone(zone).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
                val sub = "$time ${t.category}${if (t.auto) " · guess" else ""}${if (t.account.isNotEmpty()) " · " + t.account else ""}".uppercase(Locale.ENGLISH) + if (t.note.isNotEmpty() && t.payee.isNotEmpty()) " · " + t.note else ""
                val line = receiptLine(t.payee.ifEmpty { t.note.ifEmpty { "(unknown)" } }.uppercase(Locale.ENGLISH), (if (inc) "+" else "") + pbAmount(t.amount), sub, bold = inc, color = if (muted) T.sub() else T.ink())
                val row = FrameLayout(this).apply {
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    addView(line)
                    isClickable = true
                    contentDescription = "${t.payee}, ${if (inc) "credit" else "debit"} ${money(t.amount)}, ${t.category}"
                    background = ripple(if (t.id > seen) android.graphics.drawable.ColorDrawable(T.selected()) else null, 0)
                    if (t.id > seen) contentDescription = "New. $contentDescription"
                    setOnClickListener { addEntry(t) }
                    setOnLongClickListener { confirm("Delete entry?", "${t.payee} ${money(t.amount)}") { db.delete(t.id); render(false) }; true }
                }
                body.addView(row, LinearLayout.LayoutParams(-1, -2).apply { setMargins(-dp(6), 0, -dp(6), 0) })
                if (animNow && t.id > seen && printed < 5) printIn(row, 420L + 120L * printed++)  // after the paper feed; a few lines at most
            }
        }
    }

    private fun records() {
        val list = db.month(ym)
        val rg = db.reviewGroups()
        if (rg.isNotEmpty()) {
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(8), dp(10), dp(8), dp(10))
                background = ripple(rrect(android.graphics.Color.TRANSPARENT, 0).apply { setStroke(dp(2), T.ink()) }, 0)
                isClickable = true; setOnClickListener { review = true; render() }
                addView(tv("** ${rg.size} ${if (rg.size == 1) "entry" else "entries"} to sort · ${moneyShort(rg.filter { it.kind == "expense" }.sumOf { it.sum })} **".uppercase(Locale.ENGLISH), 13f, T.ink(), true).apply { gravity = Gravity.CENTER })
                addView(tv("tap · sort once, Paisa remembers", 12f, T.sub()).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        if (list.isEmpty()) {
            body.addView(emptyState(R.drawable.ic_note, "Nothing this month", "Bank SMS show up here by themselves. Tap + to add one by hand, or scan your inbox.", "Scan SMS") { scanOrAsk() })
            return
        }
        dayRows(list)
        body.addView(rule().apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12) })
        body.addView(tv("Tap an entry to edit it. Long-press to delete.", 12f, T.sub()).apply { gravity = Gravity.CENTER })
    }

    /** Each account's balance at the start and end of the month. */
    private fun accounts() {
        val openBal = db.balances(ym); val closeBal = db.balances(ym.plusMonths(1))
        // the month's money, moved here from Transactions: balances carry forward, so this month opens with last month's close
        val (inc, exp) = db.totals(ym)
        val net = inc - exp
        val opening = openBal.values.sum(); val closing = closeBal.values.sum()
        val moved = db.ignoredNet(ym)
        fun bal(v: Long) = pbAmount(v) + if (v >= 0) " CR" else " DR"
        fun gap(v: View) = v.apply { setPadding(0, dp(3), 0, dp(3)) }
        body.addView(sectionTitle("This month").apply { setPadding(0, dp(8), 0, dp(4)) })
        body.addView(gap(receiptLine("OPENING", bal(opening), color = if (opening >= 0) T.ink() else T.warn())).apply { contentDescription = "Opening balance, carried from last month, " + money(opening) })
        body.addView(gap(receiptLine("SPENT", pbAmount(exp), bold = true, big = true)))
        body.addView(gap(receiptLine("INCOME", pbAmount(inc))))
        body.addView(gap(receiptLine("NET", pbAmount(net) + if (net >= 0) " CR" else " DR", bold = true, color = if (net >= 0) T.ink() else T.warn())).apply {
            contentDescription = "Net " + (if (net >= 0) "saved " else "overspent ") + money(kotlin.math.abs(net))
        })
        if (moved != 0L) body.addView(gap(receiptLine("TRANSFERS, CARD BILLS", (if (moved > 0) "+" else "−") + pbAmount(moved), color = T.sub())))
        body.addView(gap(receiptLine("CLOSING", bal(closing), bold = true, color = if (closing >= 0) T.ink() else T.warn())).apply { contentDescription = "Closing balance " + money(closing) + ", carried to next month" })
        body.addView(rule())
        body.addView(sectionTitle("Balances").apply { setPadding(0, dp(4), 0, dp(4)) })
        val names = (openBal.keys + closeBal.keys).filter { (openBal[it] ?: 0L) != 0L || (closeBal[it] ?: 0L) != 0L || it.isNotEmpty() }.sortedWith(compareBy({ it.isEmpty() }, { it.lowercase() }))
        if (names.isEmpty()) { body.addView(emptyState(R.drawable.ic_c_cash, "No accounts yet", "Accounts and cards show up here from your bank SMS. Add cash or a wallet in Settings.")); return }
        names.forEach { n ->
            val c = closeBal[n] ?: 0L
            body.addView(receiptLine(n.ifEmpty { "No account" }.uppercase(Locale.ENGLISH), pbAmount(c) + if (c >= 0) " CR" else " DR",
                db.type(n).let { if (it.isEmpty()) "" else "$it · " } + "opened with " + pbAmount(openBal[n] ?: 0L), bold = true, color = if (c >= 0) T.ink() else T.warn()).apply {
                setPadding(0, dp(6), 0, dp(6)); contentDescription = "${n.ifEmpty { "No account" }}, balance " + money(c)
            })
        }
        body.addView(rule())
        body.addView(tv("Balances at the end of the month. Rename, merge or set opening balances in Settings.", 12f, T.sub()))
    }

    private fun analyse() {
        body.addView(segmented(listOf("Spends", "Income"), if (kind == "expense") 0 else 1) { kind = if (it == 0) "expense" else "income"; render() })
        body.addView(vspace(16))
        val slices = db.byCategory(kind, ym)
        val total = slices.sumOf { it.amount }
        val (inc, exp) = db.totals(ym)
        if (total == 0L) { body.addView(emptyState(R.drawable.ic_stats, "No data", "Nothing in this month yet.")); return }
        val grows = ArrayList<(Float) -> Unit>()

        // statement of the month: one printed line per category, dot-matrix share bar, total at the foot
        body.addView(card().apply {
            setPadding(0, dp(4), 0, dp(4))
            slices.forEach { sl ->
                val bar = BlockBarView(this@MainActivity).apply { frac = sl.amount.toFloat() / total; color = T.accent() }
                grows.add { bar.grow = it; bar.invalidate() }
                addView(LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8))
                    contentDescription = "${sl.name}, ${money(sl.amount)}, ${pct(sl.amount, total)}"
                    addView(tv(sl.name, 13f, T.ink(), true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(dp(100), -2))
                    addView(bar, LinearLayout.LayoutParams(0, dp(10), 1f).apply { setMargins(dp(4), 0, dp(10), 0) })
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.END
                        addView(tv(pbAmount(sl.amount), 13f, T.ink(), false, true))
                        addView(tv(pct(sl.amount, total), 10f, T.sub()).apply { typeface = Fonts.mono })
                    }, LinearLayout.LayoutParams(dp(COL_W), -2))
                })
                addView(vline(1))
            }
            addView(LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(4))
                addView(tv("TOTAL", 13f, T.ink(), false, true).apply { letterSpacing = 0.06f }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(tv(pbAmount(total), 15f, T.ink(), false, true))
            })
            if (kind == "expense") {
                val prev = db.totals(ym.minusMonths(1)).second
                val d = if (prev > 0) " · ${if (exp >= prev) "+" else ""}${(exp - prev) * 100 / prev}% vs last month" else ""
                val left = inc - exp
                addView(tv((if (left >= 0) "Saved ${money(left / 100 * 100)} of ${money(inc / 100 * 100)} income" else "Spent ${money(-left / 100 * 100)} more than income") + d, 12f, if (left >= 0) T.sub() else T.warn()).apply { setPadding(0, dp(4), 0, 0) })
            }
        })

        val top = db.topPayees(kind, ym, 5)
        if (top.isNotEmpty()) {
            body.addView(vspace(12)); body.addView(rule()); body.addView(sectionTitle(if (kind == "expense") "Top spends" else "Top sources")); body.addView(vspace(4))
            top.forEach { body.addView(receiptLine(it.name.uppercase(Locale.ENGLISH), pbAmount(it.amount)).apply { setPadding(0, dp(4), 0, dp(4)) }) }
        }

        body.addView(vspace(12)); body.addView(rule()); body.addView(sectionTitle(if (kind == "expense") "Spend by category" else "Income by category")); body.addView(vspace(6))
        body.addView(card().apply {
            val pie = PieView(this@MainActivity).apply {
                parts = slices.map { PieView.Part(it.name, it.amount, it.id.toInt()) }
            }
            grows.add { pie.grow = it; pie.invalidate() }
            addView(pie)
            // key: colour, name and share, wrapped over rows of two
            slices.chunked(2).forEach { row ->
                addView(LinearLayout(this@MainActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, 0)
                    row.forEach { sl ->
                        addView(LinearLayout(this@MainActivity).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            addView(View(this@MainActivity).apply { background = rrect(T.chartColor(sl.id.toInt()), 1) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(6) })
                            addView(tv("${sl.name} ${pct(sl.amount, total)}", 11f, T.sub()).apply { typeface = Fonts.mono; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                    }
                })
            }
        })
        // one authored moment: the share blocks print in and the pie sweeps open, together
        grows.forEach { it(0f) }
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; startDelay = 120; interpolator = EASE
            addUpdateListener { a -> grows.forEach { it(a.animatedValue as Float) } }
            start()
        }
    }

    /** Every entry still in Other (or only guessed), newest first. Each pick is one example the learner compares new entries with. */
    private fun review() {
        val groups = db.reviewGroups()
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(iconButton(R.drawable.ic_prev, "Back", T.ink()) { review = false; render() })
        head.addView(tv("${groups.size} to sort", 15f, T.sub()), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        body.addView(head)
        body.addView(tv("Tap an entry to see its SMS. Pick a category and save. Paisa learns from the payee, amount, time and account. If you sort one payee two ways, the amount decides, and unclear entries stay here. Guesses (Paisa's own) are listed too: confirm or fix them.", 13f, T.sub()).apply { setPadding(dp(4), dp(4), dp(4), dp(12)) })
        if (groups.isEmpty()) { body.addView(emptyState(R.drawable.ic_note, "All sorted", "Every payee has a category.")); return }
        groups.forEach { g ->
            val up = g.kind == "income"
            val sub = (Instant.ofEpochMilli(g.date).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)) + " · " + (if (g.guess.isNotEmpty()) "guessed ${g.guess}" else if (up) "Other income" else "Other")).uppercase(Locale.ENGLISH)
            body.addView(FrameLayout(this).apply {
                setPadding(dp(6), dp(8), dp(6), dp(8)); background = ripple(null, 0); isClickable = true
                addView(receiptLine(g.payee.uppercase(Locale.ENGLISH), (if (up) "+" else "−") + pbAmount(g.sum), sub, bold = up))
                contentDescription = "${g.payee}, ${if (up) "credit" else "debit"} ${money(g.sum)}"
                setOnClickListener { db.txn(g.id)?.let { addEntry(it) } }
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(-dp(6), 0, -dp(6), 0) })
        }
    }

    private val ACCOUNT_TYPES = listOf("Savings", "Current", "Credit card", "Cash", "Wallet", "Other")

    /** Settings: patterns that keep matching entries out of every total. */
    private fun settings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(4)) }
        val d = android.app.AlertDialog.Builder(this, dialogTheme()).setTitle("Settings")
            .setView(ScrollView(this).apply { addView(box) }).setPositiveButton("Done", null).setNeutralButton("Add pattern", null).show().sheet(full = true)
        var ck = "expense"  // kind shown in the Categories section
        fun fill() {
            box.removeAllViews()
            box.addView(tv("Theme", 12f, T.sub()))
            box.addView(segmented(listOf("System", "Light", "Dark"), T.mode) { m ->
                if (m != T.mode) { prefs.edit().putInt("theme", m).apply(); d.dismiss(); recreate(); overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(20) })
            box.addView(tv("Review reminder", 12f, T.sub()))
            val rf = prefs.getInt("remFreq", Remind.OFF); val rm = prefs.getInt("remMin", 20 * 60)
            fun remSet(k: String, v: Int) { prefs.edit().putInt(k, v).apply(); Reminder.schedule(this); fill() }
            box.addView(segmented(listOf("Off", "Daily", "Weekly", "Monthly"), rf) { remSet("remFreq", it) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            if (rf != Remind.OFF) {
                box.addView(field("Time", java.time.LocalTime.of(rm / 60, rm % 60).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))) {
                    android.app.TimePickerDialog(this, { _, h, m -> remSet("remMin", h * 60 + m) }, rm / 60, rm % 60, false).show()
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                if (rf == Remind.WEEKLY) {
                    val dow = prefs.getInt("remDow", 7)
                    box.addView(field("Day", java.time.DayOfWeek.of(dow).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH)) {
                        pick("Day of the week", (1..7).map { java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) }, dow - 1) { remSet("remDow", it + 1) }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                }
                if (rf == Remind.MONTHLY) {
                    val dom = prefs.getInt("remDom", 1)
                    box.addView(field("Day of the month", dom.toString()) {
                        ask("Day of the month", "1 to 31", dom.toString()) { v ->
                            val n = v.trim().toIntOrNull()
                            if (n == null || n !in 1..31) Toast.makeText(this, "Enter 1 to 31", Toast.LENGTH_SHORT).show() else remSet("remDom", n)
                        }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                }
            }
            box.addView(tv("A notification asks you to review your expenses. A day after the month ends (for example 31) uses the last day of a short month.", 12f, T.sub()).apply { setPadding(0, dp(6), 0, dp(20)) })
            box.addView(tv("Read SMS from", 12f, T.sub()))
            box.addView(field("Start date", java.time.LocalDate.ofEpochDay(SmsStore.day(this)).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH))) {
                val cur = java.time.LocalDate.ofEpochDay(SmsStore.day(this))
                val picker = android.app.DatePickerDialog(this, { _, y, mo, dd ->
                    val nd = java.time.LocalDate.of(y, mo + 1, dd)
                    fun apply() { SmsStore.setDay(this, nd.toEpochDay()); fill(); scan(true) }
                    when {
                        nd == cur -> {}
                        nd.isAfter(cur) -> confirm("Remove older entries?", "Every SMS entry before ${nd.format(dayFmt)} is deleted. Entries you added by hand stay. This cannot be undone.") { apply() }
                        else -> apply()
                    }
                }, cur.year, cur.monthValue - 1, cur.dayOfMonth)
                picker.datePicker.maxDate = System.currentTimeMillis()
                picker.show()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            box.addView(tv("SMS and entries before this day are ignored. Move it earlier to read more of the inbox; later removes older entries.", 12f, T.sub()).apply { setPadding(0, dp(6), 0, dp(20)) })
            box.addView(tv("Categories", 15f, T.ink(), false, true))
            box.addView(tv("Tap a name to rename it, ✕ to delete it. Its entries follow and stay in the totals. Ignore and Other keep their names: the totals depend on them.", 12f, T.sub()))
            box.addView(segmented(listOf("Spends", "Income"), if (ck == "expense") 0 else 1) { ck = if (it == 0) "expense" else "income"; fill() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(2) })
            val list = db.cats(ck)
            // one compact chip per category: colour dot, name, entry count, ✕. [name] null = the "new category" chip.
            fun chip(name: String?): LinearLayout {
                val fixed = name != null && name in FIXED_CATS
                return LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), 0, dp(4), 0)
                    background = ripple(rrect(T.surfaceHi(), 4), 4)
                    if (name == null) { addView(icon(R.drawable.ic_add, T.accent(), 16)); addView(hspace(6)) }
                    else addView(View(this@MainActivity).apply { background = rrect(T.chartColor(T.catIdxOf(ck, name, list)), 1) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(8) })
                    val label = android.text.SpannableString((name ?: "New category") + if (name == null) "" else "  " + db.catCount(ck, name))
                    if (name != null) {
                        val from = name.length + 2
                        label.setSpan(android.text.style.ForegroundColorSpan(T.sub()), from, label.length, 0)
                        label.setSpan(android.text.style.RelativeSizeSpan(0.8f), from, label.length, 0)
                    }
                    addView(tv(name ?: "New category", 14f, if (name == null) T.accent() else T.ink(), true).apply {
                        text = label; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    when {
                        name == null -> setOnClickListener { ask("New category", "Name") { db.addCat(ck, it.take(24)); fill(); render(false) } }
                        fixed -> addView(hspace(6))
                        else -> {
                            addView(FrameLayout(this@MainActivity).apply {
                                background = ripple(null, 12)
                                contentDescription = "Delete $name"
                                addView(icon(R.drawable.ic_close, T.sub(), 16), FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER))
                                setOnClickListener {
                                    val n = db.catCount(ck, name)
                                    val other = if (ck == "income") "Other income" else "Other"
                                    confirm("Delete \"$name\"?", if (n == 0) "No entries use it." else "Its $n ${if (n == 1) "entry moves" else "entries move"} to $other. The money stays in the totals.") { db.delCat(ck, name); fill(); render(false) }
                                }
                            }, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.MATCH_PARENT))
                            isClickable = true
                            setOnClickListener { ask("Rename category", "Name", name) { db.renameCat(ck, name, it.take(24)); fill(); render(false) } }
                        }
                    }
                }
            }
            (list.map { chip(it) } + chip(null)).chunked(2).forEach { pair ->
                box.addView(LinearLayout(this).apply {
                    pair.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(0, dp(40), 1f).apply { if (i == 1) leftMargin = dp(8) }) }
                    if (pair.size == 1) addView(View(this@MainActivity), LinearLayout.LayoutParams(0, dp(40), 1f))
                }, LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(4) })
            }
            box.addView(vspace(20))
            box.addView(tv("Accounts and cards", 15f, T.ink(), false, true))
            box.addView(tv("Found from your SMS. Opening balance = what the account held on your SMS start date (use - for card dues). Every month's balance carries on from it.", 12f, T.sub()))
            db.accounts().forEach { a ->
                val o = db.opening(a); val ty = db.type(a); val lm = db.limit(a)
                fun amt(v: String, set: (Long) -> Unit) { val p = parseMoney(v); if (p == null) Toast.makeText(this, "Not an amount", Toast.LENGTH_SHORT).show() else { set(p); fill(); render(false) } }
                fun plain(x: Long) = if (x == 0L) "" else java.math.BigDecimal(x).movePointLeft(2).toPlainString()
                box.addView(listRow(letterAvatar(a, 3, 32), a, (if (ty.isEmpty()) "" else "$ty · ") + "Opening " + money(o) + (if (lm > 0) " · Limit " + money(lm) else "") + " · tap to edit", null, onClick = {
                    pick(a, listOf("Set opening balance", "Set type", "Set monthly limit", "Rename")) { i ->
                        when (i) {
                            0 -> ask("Opening balance: $a", "Amount, e.g. 25000", plain(o)) { v -> amt(v) { db.setOpening(a, it) } }
                            1 -> pick("Account type", ACCOUNT_TYPES) { j -> db.setType(a, ACCOUNT_TYPES[j]); fill(); render(false) }
                            2 -> ask("Monthly limit: $a", "Amount, or 0 for none", plain(lm)) { v -> amt(v) { db.setLimit(a, maxOf(it, 0L)) } }
                            else -> ask("Rename account", "Name", a) { db.renameAccount(a, it.take(30)); fill(); render(false) }
                        }
                    }
                }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
            box.addView(listRow(iconAvatar(R.drawable.ic_add, T.accent(), 32), "Add account", "Cash, wallet, or a bank with no SMS", null,
                onClick = { ask("New account", "e.g. Cash, Wallet") { db.addAccount(it.take(30)); fill(); render(false) } }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            val wp = prefs.getInt("warnPct", 80)
            box.addView(field("Warn at", "$wp% of the limit") {
                ask("Warn at (% of limit)", "1 to 99", wp.toString()) { v ->
                    val n = v.trim().toIntOrNull()
                    if (n == null || n !in 1..99) Toast.makeText(this, "Enter 1 to 99", Toast.LENGTH_SHORT).show() else { prefs.edit().putInt("warnPct", n).apply(); fill() }
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            box.addView(tv("You get one warning at this share of an account's monthly limit, and one when the limit is reached.", 12f, T.sub()).apply { setPadding(0, dp(6), 0, 0) })
            box.addView(vspace(20))
            box.addView(tv("Leave out of totals", 15f, T.ink(), false, true))
            box.addView(tv("Entries whose payee or SMS text matches a pattern stay in the list but are not counted. Case ignored; regex works (e.g. cred|self transfer).", 12f, T.sub()))
            db.patterns().forEach { p ->
                box.addView(listRow(iconAvatar(R.drawable.ic_c_transfer, T.sub(), 32), p, "Tap to remove", null,
                    onClick = { confirm("Remove pattern?", p) { db.delPattern(p); fill(); render(false) } }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
        }
        fill()
        d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener { ask("New pattern", "e.g. self transfer") { db.addPattern(it); fill(); render(false) } }
    }

    /** Add (t = null) or edit an entry: type, amount, payee, category, date. */
    private fun addEntry(t: Txn? = null) {
        var k = t?.kind ?: "expense"; var cat = t?.category ?: ""
        var acc = t?.account ?: prefs.getString("lastAcct", "").orEmpty()  // a new entry starts on the account you used last
        var day = t?.let { Instant.ofEpochMilli(it.date).atZone(ZoneId.systemDefault()).toLocalDate() } ?: java.time.LocalDate.now()
        val amt = input("₹0", true).apply { textSize = 30f; typeface = Fonts.display; fontFeatureSettings = "tnum"; setPadding(dp(4), dp(8), dp(4), dp(8)) }
        val who = input("Payee")
        val note = input("Note")
        if (t != null) { amt.setText(java.math.BigDecimal(t.amount).movePointLeft(2).toPlainString()); who.setText(t.payee); note.setText(t.note) }
        fun catText() = if (cat.isEmpty()) "Auto from payee" else cat
        lateinit var catF: LinearLayout; lateinit var dayF: LinearLayout; lateinit var accF: LinearLayout
        fun accText() = acc.ifEmpty { "No account" }
        accF = field("Account or card", accText()) { chooseAccount(db, acc) { acc = it; accF.setFieldValue(accText()) } }
        catF = field("Category", catText()) { chooseCategory(db, k, cat) { cat = it; catF.setFieldValue(catText()) } }
        dayF = field("Date", day.format(dayFmt)) { android.app.DatePickerDialog(this, { _, y, mo, dd -> day = java.time.LocalDate.of(y, mo + 1, dd); dayF.setFieldValue(day.format(dayFmt)) }, day.year, day.monthValue - 1, day.dayOfMonth).show() }
        val kindSeg = LinearLayout(this)
        fun seg() { kindSeg.removeAllViews(); kindSeg.addView(segmented(listOf("Spend", "Income"), if (k == "expense") 0 else 1) { k = if (it == 0) "expense" else "income"; cat = ""; catF.setFieldValue(catText()); seg() }, LinearLayout.LayoutParams(-1, -2)) }
        seg()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(4))
            listOf<Pair<View, Int>>(kindSeg to 4, amt to 16, who to 4, note to 4, catF to 20, accF to 12, dayF to 12).forEach { (v, top) -> addView(v, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }) } }
        t?.let { db.sms(it.id) }?.let { (from, text) ->
            box.addView(tv("SMS from $from", 12f, T.sub()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
            box.addView(tv(text, 13f, T.ink()).apply { setTextIsSelectable(true); setPadding(dp(12), dp(10), dp(12), dp(10)); background = rrect(T.surfaceHi(), 4); typeface = Fonts.mono; textSize = 12f },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        val b = android.app.AlertDialog.Builder(this, dialogTheme()).setTitle(if (t == null) "Add entry" else "Edit entry").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null)
        if (t != null) b.setNeutralButton("Delete") { _, _ -> confirm("Delete entry?", "${t.payee} ${money(t.amount)}") { db.delete(t.id); render(false) } }
        val d = b.show().sheet()
        d.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)?.setTextColor(T.warn())
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val p = parseMoney(amt.text.toString())
            if (p == null || p <= 0) { amt.error = "Enter an amount"; return@setOnClickListener }
            val name = who.text.toString().trim(); val nt = note.text.toString().trim()
            val z = ZoneId.systemDefault()
            val same = t != null && Instant.ofEpochMilli(t.date).atZone(z).toLocalDate() == day  // unchanged day keeps its time
            val ms = if (same) t!!.date else day.atTime(java.time.LocalTime.now()).atZone(z).toInstant().toEpochMilli()
            val guess = cat.ifEmpty { categorize(k, name, "") }
            if (t == null) { val nid = db.add("manual|" + java.util.UUID.randomUUID(), k, p, ms, name, guess, cat.isNotEmpty(), acc, nt); if (nid != -1L) runCatching { Tag.limit(this, db, nid) }; prefs.edit().putString("lastAcct", acc).apply() }
            else {
                val e = Txn(t.id, k, p, ms, name, guess, account = acc, note = nt)
                db.update(e)
                if (k == t.kind && (guess != t.category || t.auto)) db.setCategory(e, guess)  // one more example for the learner; saving a guess confirms it
            }
            if (t != null) Tag.cancel(this, t.id)  // sorted here: its notification has nothing left to ask
            ym = YearMonth.from(day); d.dismiss(); render()
        }
    }

    /** In-app splash after the blank system one: the slip feeds out of the slot, "paisa" prints letter by letter, then the slip tears off. Tap skips it. */
    private fun splash(root: FrameLayout) {
        val ov = FrameLayout(this).apply { setBackgroundColor(T.bg()); isClickable = true; contentDescription = "Paisa"; elevation = dp(8).toFloat() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(View(this).apply { background = rrect(T.slot(), 6); elevation = dp(1).toFloat() }, LinearLayout.LayoutParams(dp(132), dp(12)))
        val slip = icon(R.drawable.ic_mark, T.chromeInk(), 104).apply { imageTintList = null }
        col.addView(FrameLayout(this).apply { clipChildren = true; addView(slip, FrameLayout.LayoutParams(dp(104), dp(104))) },
            LinearLayout.LayoutParams(dp(104), dp(104)).apply { topMargin = -dp(4) })
        val word = PrintWordView(this, "paisa", 46f)
        col.addView(word, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        val sub = tv((LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) + " · SMS read · offline").uppercase(Locale.ENGLISH), 11f, T.chromeSub()).apply { letterSpacing = 0.1f; alpha = 0f }
        col.addView(sub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })
        ov.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        root.addView(ov, FrameLayout.LayoutParams(-1, -1))
        var done = false
        fun close() { if (done) return; done = true; ov.animate().alpha(0f).setDuration(200).withEndAction { root.removeView(ov) }.start() }
        ov.setOnClickListener { close() }
        val n = 5
        slip.translationY = -dp(114).toFloat()
        // chained, not timed: a slow cold start delays the first frame, and a fixed timer then closed the splash mid-word
        slip.animate().translationY(0f).setStartDelay(120).setDuration(480).setInterpolator(steps(8)).withEndAction {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 500; interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { a -> word.chars = ((a.animatedValue as Float) * n).toInt().coerceAtMost(n) }  // whole characters, like a print head
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        word.chars = n; word.head = false
                        sub.animate().alpha(1f).setDuration(220).withEndAction {
                            // tear off: the printed slip drops and tilts away, then the roll shows
                            col.animate().translationY(dp(40).toFloat()).rotation(-3f).alpha(0f).setStartDelay(450).setDuration(260)
                                .setInterpolator(android.view.animation.AccelerateInterpolator()).withEndAction { close() }.start()
                        }.start()
                    }
                })
                start()
            }
        }.start()
        root.postDelayed({ close() }, 4000)  // safety net if the chain never finishes
    }
}
