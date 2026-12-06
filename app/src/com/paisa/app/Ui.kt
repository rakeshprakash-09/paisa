package com.paisa.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

val MEDIUM: Typeface get() = Fonts.semi

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).toInt()

fun Context.rrect(color: Int, radius: Int = 6, stroke: Int? = null): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radius).toFloat()
        setColor(color)
        if (stroke != null) setStroke(dp(1), stroke)
    }

fun Context.ripple(content: Drawable?, radius: Int = 0): RippleDrawable {
    val mask = GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setColor(Color.WHITE) }
    return RippleDrawable(ColorStateList.valueOf(T.ripple()), content, mask)
}

fun withAlpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a shl 24)

/** Type roles: sizes in sp (TextView default), semibold instead of faux bold, money in the fixed-width mono. */
fun Context.tv(s: String, size: Float = 15f, color: Int = T.ink(), bold: Boolean = false, display: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (display) Fonts.display else if (bold) Fonts.semi else Fonts.body
        includeFontPadding = false
    }

fun Context.icon(res: Int, tint: Int = T.sub(), size: Int = 24): ImageView =
    ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        layoutParams = ViewGroup.LayoutParams(dp(size), dp(size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** 48dp touch target, centred 24dp glyph. */
fun Context.iconButton(res: Int, desc: String, tint: Int = T.ink(), onClick: () -> Unit): FrameLayout =
    FrameLayout(this).apply {
        background = ripple(null, 24)
        contentDescription = desc
        isClickable = true
        addView(icon(res, tint, 24), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { onClick() }
    }

fun Context.vline(h: Int = 1, color: Int = T.divider()): View =
    View(this).apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h)); setBackgroundColor(color) }

fun Context.vspace(h: Int): View =
    View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }

fun Context.hspace(w: Int): View =
    View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(w), 1) }

/** Rows printed straight on the paper: no box. [radius] is kept for callers; the roll has no cards. */
@Suppress("UNUSED_PARAMETER")
fun Context.group(radius: Int = 0): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

/** One block of the receipt, closed by a dashed rule. */
@Suppress("UNUSED_PARAMETER")
fun Context.card(radius: Int = 6): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(0, dp(4), 0, dp(4))
}

/** Dashed rule across the paper, between receipt blocks. */
fun Context.rule(): View = View(this).apply {
    background = GradientDrawable().apply { setStroke(dp(2), T.ink(), dp(6).toFloat(), dp(4).toFloat()); shape = GradientDrawable.LINE }
    setLayerType(View.LAYER_TYPE_SOFTWARE, null)  // dashed strokes need software drawing below API 28
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14))
}

/** Receipt line: label, dotted leader, amount. [sub] prints small under it. The amount never wraps; the label ellipsizes. */
fun Context.receiptLine(label: String, amount: String, sub: String? = null, bold: Boolean = false, color: Int = T.ink(), big: Boolean = false): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(this@receiptLine).apply {
            gravity = Gravity.BOTTOM
            addView(LeaderTextView(this@receiptLine).apply {
                text = label; textSize = 14f; setTextColor(color); typeface = if (bold) Fonts.semi else Fonts.body; includeFontPadding = false
                setSingleLine(); ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, 0, dp(6), 0)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(tv(amount, if (big) 20f else 14f, color, bold).apply { setSingleLine() })
        })
        if (!sub.isNullOrBlank()) addView(tv(sub, 12f, T.sub()).apply { setPadding(0, dp(2), 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    }

/** Add rows with an inset divider between them. */
fun LinearLayout.addRows(rows: List<View>, insetDp: Int = 70) {
    rows.forEachIndexed { i, r ->
        if (i > 0) {
            val d = context.vline(1)
            (d.layoutParams as LinearLayout.LayoutParams).leftMargin = context.dp(insetDp)
            addView(d)
        }
        addView(r)
    }
}

/** Payee tile: an outlined box with the initial in print mono, like a passbook column cell. */
fun Context.letterAvatar(label: String, colorIdx: Int, size: Int = 40): TextView {
    return tv(label.trim().take(1).uppercase().ifEmpty { "?" }, 16f, T.ink(), false, true).apply {
        gravity = Gravity.CENTER
        background = rrect(android.graphics.Color.TRANSPARENT, 4, T.outline())
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }
}

/** Outlined tile: drawn glyph in [color] inside a hairline box. */
fun Context.iconAvatar(res: Int, color: Int, size: Int = 40): FrameLayout =
    FrameLayout(this).apply {
        background = rrect(android.graphics.Color.TRANSPARENT, 4, T.outline())
        addView(icon(res, color, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

/** Drawn glyph per category; a tag for ones you add yourself. */
fun catIcon(name: String): Int = when (name) {
    "Food" -> R.drawable.ic_c_food; "Groceries" -> R.drawable.ic_c_groceries; "Transport" -> R.drawable.ic_c_transport
    "Shopping" -> R.drawable.ic_c_shopping; "Bills" -> R.drawable.ic_c_bills; "Health" -> R.drawable.ic_c_health
    "Fun" -> R.drawable.ic_c_fun; "Rent" -> R.drawable.ic_c_rent; "Cash" -> R.drawable.ic_c_cash
    "Investment" -> R.drawable.ic_c_invest; "Ignore" -> R.drawable.ic_c_transfer; "Other", "Other income" -> R.drawable.ic_c_other
    "Salary" -> R.drawable.ic_c_salary; "Interest" -> R.drawable.ic_c_interest; "Refund" -> R.drawable.ic_c_refund
    else -> R.drawable.ic_c_custom
}

/** Form row that opens a chooser: small label over the value, chevron at the end. */
fun Context.field(label: String, value: String, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(56)
    setPadding(dp(16), dp(8), dp(12), dp(8))
    background = ripple(rrect(Color.TRANSPARENT, 2, T.outline()), 2)
    isClickable = true
    val col = LinearLayout(this@field).apply { orientation = LinearLayout.VERTICAL }
    col.addView(tv(label, 12f, T.sub()))
    col.addView(tv(value, 16f, T.ink(), true).apply { tag = "v"; setPadding(0, dp(2), 0, 0) })
    addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    addView(icon(R.drawable.ic_next, T.sub(), 20))
    setOnClickListener { onClick() }
}
fun LinearLayout.setFieldValue(v: String) { findViewWithTag<TextView>("v").text = v }

/** Standard list row: leading, two text lines, trailing. */
fun Context.listRow(
    leading: View?, title: String, sub: String?, trailing: View?,
    onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null
): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(60)
    setPadding(dp(4), dp(8), dp(4), dp(8))
    if (leading != null) {
        addView(leading)
        addView(hspace(14))
    }
    val mid = LinearLayout(this@listRow).apply { orientation = LinearLayout.VERTICAL }
    mid.addView(tv(title, 16f, T.ink(), true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
    if (!sub.isNullOrBlank()) mid.addView(tv(sub, 13f, T.sub()).apply {
        setPadding(0, dp(2), 0, 0); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
    })
    addView(mid, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    if (trailing != null) {
        addView(hspace(12))
        addView(trailing)
    }
    if (onClick != null) {
        background = ripple(null, 0)
        isClickable = true
        setOnClickListener { onClick() }
    }
    if (onLong != null) setOnLongClickListener { onLong(); true }
}

/** Section label in print mono capitals, like a passbook column head. */
fun Context.sectionTitle(s: String): TextView =
    tv(s.uppercase(Locale.ENGLISH), 13f, T.ink(), false, true).apply { letterSpacing = 0.14f; setSingleLine(); gravity = Gravity.CENTER; setPadding(dp(4), 0, dp(8), 0) }  // single line: letter spacing can measure short and wrap the last letter

/** Amount as the passbook prints it: Indian grouping, two decimals, no sign (the column says which way). */
fun pbAmount(paise: Long): String = nf.format(abs(paise) / 100.0)

const val COL_W = 96  // fits 1,00,000.00 at 13sp Space Mono

/** Exponential ease-out: quick start, long settle. */
val EASE = android.view.animation.PathInterpolator(0.16f, 1f, 0.3f, 1f)

/** [n] equal jumps instead of a glide: the roll moves like a printer's paper feed. */
fun steps(n: Int) = android.animation.TimeInterpolator { t -> kotlin.math.floor(t * n) / n }

/** Paper feed: the roll drops 58 dp in 9 steps. System "remove animations" zeroes the duration by itself. */
fun feed(v: View) {
    v.translationY = -v.context.dp(58).toFloat()
    v.animate().translationY(0f).setDuration(420).setInterpolator(steps(9)).start()
}

/** Print reveal: the view shows left to right in character-sized steps, then flashes the highlight once. */
fun printIn(v: View, delay: Long = 0) {
    if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
    val bg = v.background
    v.clipBounds = android.graphics.Rect()  // hidden during the feed delay, not shown and then blanked
    android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 480; startDelay = delay; interpolator = steps(24)
        addUpdateListener { a -> v.clipBounds = android.graphics.Rect(0, 0, (v.width * (a.animatedValue as Float)).toInt(), v.height) }
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: android.animation.Animator) {
                v.clipBounds = null
                android.animation.ValueAnimator.ofArgb(0xFFFFD45C.toInt(), T.selected()).apply {
                    duration = 900; addUpdateListener { f -> v.setBackgroundColor(f.animatedValue as Int) }
                    addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(x: android.animation.Animator) { v.background = bg } })
                }.start()
            }
        })
    }.start()
}

/** Primary = cover-blue fill. Tonal = selected-container fill. */
fun Context.button(label: String, filled: Boolean = true, color: Int = -1, tonal: Boolean = true): TextView {
    val fg = if (filled) T.onPrimary() else if (color != -1) color else T.onSelected()
    val bgc = if (filled) T.primary() else if (tonal) T.selected() else Color.TRANSPARENT
    return tv(label, 15f, fg, true).apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        setPadding(dp(22), dp(12), dp(22), dp(12))
        background = ripple(rrect(bgc, 2, if (!filled && !tonal) T.ink() else null), 2)
        isClickable = true
    }
}

fun Context.tap(v: View, block: () -> Unit) { v.setOnClickListener { block() } }

/** Segmented buttons: one selected container, labels at 14sp. */
fun Context.segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke(dp(2), T.ink()) }
        setPadding(dp(2), dp(2), dp(2), dp(2))
        labels.forEachIndexed { i, l ->
            val on = i == selected
            val b = tv(l.uppercase(Locale.ENGLISH), 13f, if (on) T.surface() else T.ink(), true).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(40)
                background = ripple(android.graphics.drawable.ColorDrawable(if (on) T.ink() else Color.TRANSPARENT), 0)
                isClickable = true
                contentDescription = l + if (on) ", selected" else ""
                setOnClickListener { onSelect(i) }
            }
            addView(b, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
    }

fun Context.emptyState(iconRes: Int, title: String, hint: String, action: String? = null, onAction: (() -> Unit)? = null): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(36), dp(56), dp(36), dp(24))
        addView(iconAvatar(iconRes, T.sub(), 72).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(T.surfaceHi()) }
            (getChildAt(0) as ImageView).apply {
                layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER); imageTintList = ColorStateList.valueOf(T.sub())
            }
        })
        addView(vspace(18))
        addView(tv(title, 18f, T.ink(), true).apply { gravity = Gravity.CENTER })
        addView(tv(hint, 14f, T.sub()).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0); setLineSpacing(0f, 1.15f) })
        if (action != null && onAction != null) {
            addView(vspace(20))
            addView(button(action, false).also { tap(it, onAction) })
        }
    }

/** Long amount in paise -> ₹ with Indian grouping. */
private val nf = DecimalFormat("#,##,##0.00", DecimalFormatSymbols(Locale("en", "IN")))
private val nf0 = DecimalFormat("#,##,##0", DecimalFormatSymbols(Locale("en", "IN")))
fun money(paise: Long): String = (if (paise < 0) "-" else "") + "₹" + (if (paise % 100 == 0L) nf0 else nf).format(abs(paise) / 100.0)
fun moneyShort(paise: Long): String {
    val a = abs(paise)
    val s = when {
        a >= 100_000_00L -> String.format(Locale.US, "%.1fL", a / 100_000_00.0)
        a >= 1_000_00L -> String.format(Locale.US, "%.1fk", a / 1_000_00.0)
        else -> (a / 100).toString()
    }
    return (if (paise < 0) "-₹" else "₹") + s
}

/** Simple list chooser dialog. */
fun Context.pick(title: String, items: List<String>, selected: Int = -1, onPick: (Int) -> Unit) {
    AlertDialog.Builder(this, dialogTheme())
        .setTitle(title)
        .setSingleChoiceItems(items.toTypedArray(), selected) { d, i -> onPick(i); d.dismiss() }
        .setNegativeButton("Cancel", null)
        .show().sheet()
}

/** Show this dialog as a paper slip: torn top edge, at the bottom, full width, rising in. [full] fills the screen (Settings). */
fun AlertDialog.sheet(full: Boolean = false): AlertDialog {
    window?.apply {
        setGravity(Gravity.BOTTOM)
        setBackgroundDrawable(PaperDrawable(context))
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, if (full) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT)
        setWindowAnimations(R.style.SheetAnim)
    }
    getButton(AlertDialog.BUTTON_POSITIVE)?.apply {  // the one yellow button on the slip
        background = context.ripple(context.rrect(T.primary(), 2), 2); setTextColor(T.onPrimary()); setPadding(context.dp(20), 0, context.dp(20), 0)
    }
    return mono()
}

/** Title and buttons in the receipt face: AlertDialog draws them in the system font otherwise. Call after show(). */
fun AlertDialog.mono(): AlertDialog {
    findViewById<TextView>(context.resources.getIdentifier("alertTitle", "id", "android"))?.apply { typeface = Fonts.semi; textSize = 16f }
    findViewById<TextView>(android.R.id.message)?.typeface = Fonts.body
    listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL).forEach { getButton(it)?.typeface = Fonts.semi }
    return this
}

fun Context.dialogTheme(): Int = R.style.DialogLight  // paper in both schemes

fun Context.alert(title: String, msg: String) {
    AlertDialog.Builder(this, dialogTheme()).setTitle(title).setMessage(msg)
        .setPositiveButton("OK", null).show().mono()
}

fun Context.confirm(title: String, msg: String, onYes: () -> Unit) {
    AlertDialog.Builder(this, dialogTheme()).setTitle(title).setMessage(msg)
        .setPositiveButton("Yes") { _, _ -> onYes() }
        .setNegativeButton("No", null).show().mono()
}


fun Context.input(hint: String, numeric: Boolean = false): android.widget.EditText = android.widget.EditText(this).apply {
    this.hint = hint
    setTextColor(T.ink()); setHintTextColor(T.sub()); typeface = Fonts.body
    inputType = if (numeric) android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL else android.text.InputType.TYPE_CLASS_TEXT
}

/** Ask for a text value (or amount), then hand it back. [value] pre-fills the field, selected, for rename flows. */
fun Context.ask(title: String, hint: String, value: String = "", onOk: (String) -> Unit) {
    val e = input(hint).apply { setText(value) }
    e.selectAll()
    val box = LinearLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(e, LinearLayout.LayoutParams(-1, -2)) }
    AlertDialog.Builder(this, dialogTheme()).setTitle(title).setView(box)
        .setPositiveButton("OK") { _, _ -> e.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onOk) }
        .setNegativeButton("Cancel", null).show().mono()
}

/** Account chooser: no account, one you have, or a new one (Cash, Wallet...). [onPick] gets the name, "" for none. */
fun Context.chooseAccount(db: Db, current: String, onPick: (String) -> Unit) {
    val names = db.accounts()
    pick("Account", listOf("No account") + names + "＋ New account", names.indexOf(current) + 1) { i ->
        when {
            i == 0 -> onPick("")
            i <= names.size -> onPick(names[i - 1])
            else -> ask("New account", "e.g. Cash, Wallet") { val n = it.take(30); db.addAccount(n); onPick(n) }
        }
    }
}

/** Category chooser: a grid of tiles (glyph and name), three a row, with a search box. No "new category" tile: add those in Settings. */
fun Context.chooseCategory(db: Db, kind: String, current: String, onPick: (String) -> Unit) {
    val names = db.cats(kind)
    val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    lateinit var dlg: AlertDialog
    fun fill(f: String) {
        grid.removeAllViews()
        names.filter { it.contains(f, true) }.chunked(3).forEach { row ->
            grid.addView(LinearLayout(this).apply {
                row.forEach { n ->
                    val on = n == current
                    addView(LinearLayout(this@chooseCategory).apply {
                        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; minimumHeight = dp(72); setPadding(dp(4), dp(8), dp(4), dp(8))
                        background = ripple(if (on) rrect(T.selected(), 2, T.ink()) else rrect(Color.TRANSPARENT, 2, T.outline()), 2)
                        isClickable = true; contentDescription = n + if (on) ", selected" else ""
                        addView(icon(catIcon(n), T.ink(), 22))
                        addView(tv(n.uppercase(Locale.ENGLISH), 11f, T.ink(), true).apply { gravity = Gravity.CENTER; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(6), 0, 0) })
                        setOnClickListener { onPick(n); dlg.dismiss() }
                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
                }
                repeat(3 - row.size) { addView(View(this@chooseCategory), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }) }
            })
        }
    }
    val search = input("Search categories")
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0)
        addView(search, LinearLayout.LayoutParams(-1, -2))
        addView(android.widget.ScrollView(this@chooseCategory).apply { addView(grid) }, LinearLayout.LayoutParams(-1, dp(340)))
    }
    dlg = AlertDialog.Builder(this, dialogTheme()).setTitle("Category").setView(box).setNegativeButton("Cancel", null).create()
    search.addTextChangedListener(object : android.text.TextWatcher {
        override fun afterTextChanged(e: android.text.Editable?) = fill(e.toString().trim())
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    })
    fill("")
    dlg.show(); dlg.sheet()
}
