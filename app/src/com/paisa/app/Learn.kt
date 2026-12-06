package com.paisa.app

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min

/**
 * Learns from the entries you sorted yourself, one example per entry. Pure Kotlin (test/Test.kt runs it on a JVM).
 *
 * A payee is not enough: one shop or one person can get money for different things (ice cream and school fees).
 * So an entry is compared on payee, amount, time of day, day of month and account:
 *  - every entry you sorted for this payee has the same category -> that category, sure (works like a payee rule),
 *    but only a guess when the amount is 10x or more away from all of them (the first school fee after ice creams);
 *  - they differ, or the payee is a gateway/bank that stands for many merchants -> your entries of this payee that
 *    are closest in amount (then time, day, account) decide; the answer is only a guess, shown for you to confirm;
 *  - no clear winner, or the amount is far from all of them -> null category: the entry waits in "To sort".
 */
data class Ex(val payee: String, val amount: Long, val date: Long, val account: String = "", val category: String = "") {
    private val t = Instant.ofEpochMilli(date).atZone(ZoneId.systemDefault())
    val hour = t.hour
    val day = t.dayOfMonth
}

/** [category] null = this payee is known but the examples do not agree on this entry. */
data class Guess(val category: String?, val sure: Boolean)

/** Payment gateways, wallets and banks: one name for many merchants, so one example never sorts the rest. */
val GENERIC = Regex("""(?i)razorpay|\bpayu|cashfree|bill ?desk|ccavenue|paytm|phonepe|paypal|juspay|easebuzz|instamojo|payment|\bpay\b|\bbank\b|gateway|\bupi\b""")

class Memory(private val examples: List<Ex>, private val tau: Double = 0.4, private val minShare: Double = 0.8) {

    /** 1 for the same amount, 0 at 10x apart (log scale: ₹150 is near ₹120, far from ₹45,000). */
    private fun amountSim(a: Long, b: Long) = 1 - min(1.0, abs(ln(a.toDouble() / b)) / ln(10.0))

    // Amount carries most of the weight; time, day and account only break ties.
    private fun sim(a: Ex, b: Ex): Double {
        val h = abs(a.hour - b.hour).let { min(it, 24 - it) } / 12.0
        val d = abs(a.day - b.day).let { min(it, 31 - it) } / 15.0
        return 2 * amountSim(a.amount, b.amount) + 0.3 * (1 - h) + 0.3 * (1 - min(1.0, d)) + if (a.account == b.account) 0.3 else 0.0
    }

    /** Null when you never sorted this payee: the payee rules, keywords and Bayes then decide. */
    fun guess(x: Ex): Guess? {
        if (x.payee.isBlank()) return null
        val same = examples.filter { samePayee(it.payee, x.payee) }
        if (same.isEmpty()) return null
        val generic = GENERIC.containsMatchIn(x.payee)
        if (!generic && same.all { it.category == same[0].category }) return Guess(same[0].category, same.any { amountSim(it.amount, x.amount) > 0 })
        val scored = same.map { it to sim(it, x) }
        val (near, best) = scored.maxBy { it.second }
        if (amountSim(near.amount, x.amount) < 0.5) return Guess(null, false)  // more than ~3x from every example: no basis to guess
        // softmax over all examples: the closest dominate, but many examples of one category still add up
        val w = HashMap<String, Double>()
        for ((e, s) in scored) w[e.category] = (w[e.category] ?: 0.0) + exp((s - best) / tau)
        val top = w.maxBy { it.value }
        return Guess(if (top.value / w.values.sum() >= minShare) top.key else null, false)
    }
}

/**
 * Final (category, auto) for an entry you did not sort. [m]: the [Memory] guess; [rule]: a saved payee rule;
 * [g]: the keyword guess; [bayes]: the Bayes guess, asked only when needed. [unsorted]: Other / Other income.
 * When your examples have no answer, a keyword guess still counts (card payments stay Ignore, out of the totals).
 * A memory guess that the keywords agree with is sure.
 */
fun combine(m: Guess?, rule: String?, g: String, unsorted: Set<String>, dflt: String, bayes: () -> String?): Pair<String, Int> {
    if (m != null) return when {
        m.category != null -> m.category to (if (m.sure || m.category == g) 0 else 1)
        g !in unsorted -> g to 0
        else -> dflt to 0  // a payee you sorted two ways: neither its rule nor Bayes can choose, you do
    }
    rule?.let { return it to 0 }
    if (g !in unsorted) return g to 0
    return bayes()?.let { it to 1 } ?: (g to 0)
}
