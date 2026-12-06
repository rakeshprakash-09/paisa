package com.paisa.app

import kotlin.math.exp
import kotlin.math.ln

/**
 * Tiny on-device text classifier: multinomial Naive Bayes over character trigrams of a payee.
 * Pure Kotlin, no Android imports (test/Test.kt runs it on a plain JVM). It trains from the user's own
 * entries, so it learns merchants the keyword rules never heard of ("Thalassery Restauran" -> Food).
 *
 * It answers null instead of guessing when the payee looks unfamiliar (too few known trigrams) or the
 * top label is not clearly ahead. A person's name has no signal; a null leaves it in "Other" for the user.
 */
class Bayes(private val minShare: Double = 0.8, private val minPosterior: Double = 0.99) {
    private val counts = HashMap<String, HashMap<String, Int>>()  // label -> trigram -> n
    private val totals = HashMap<String, Int>()                   // label -> trigram total
    private val docs = HashMap<String, Int>()                     // label -> examples
    private val vocab = HashSet<String>()

    private fun grams(text: String): List<String> {
        val s = " " + text.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        return if (s.length < 3) emptyList() else (0..s.length - 3).map { s.substring(it, it + 3) }
    }

    /** [weight] > 1 counts the example several times (a payee you set by hand outweighs a keyword guess). */
    fun train(text: String, label: String, weight: Int = 1) {
        val c = counts.getOrPut(label) { HashMap() }
        for (g in grams(text)) {
            c[g] = (c[g] ?: 0) + weight
            totals[label] = (totals[label] ?: 0) + weight
            vocab.add(g)
        }
        docs[label] = (docs[label] ?: 0) + weight
    }

    private fun posterior(f: List<String>): Pair<String, Double> {
        val n = docs.values.sum().toDouble()
        val v = vocab.size
        val lp = docs.keys.associateWith { l ->
            val c = counts[l]!!; val t = totals[l]!!
            ln(docs[l]!! / n) + f.sumOf { ln(((c[it] ?: 0) + 0.5) / (t + 0.5 * v)) }
        }
        val best = lp.maxByOrNull { it.value }!!
        return best.key to 1.0 / lp.values.sumOf { exp(it - best.value) }
    }

    /**
     * Each word of the payee votes on its own, so a new place name ("Thalassery") cannot hide a clear
     * "Restauran". A word votes only when most of its trigrams are known and one label is clearly ahead.
     * Two words that vote for different labels cancel out (null).
     */
    fun predict(text: String): String? {
        if (docs.isEmpty()) return null
        val votes = text.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().split(' ')
            .filter { it.length >= 4 }
            .mapNotNull { w ->
                val f = grams(w)
                if (f.count { it in vocab } < f.size * minShare) null
                else posterior(f).takeIf { it.second >= minPosterior }
            }
        val labels = votes.map { it.first }.toSet()
        return if (labels.size == 1) labels.first() else null
    }
}
